import json
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Literal

from fastapi import FastAPI
from nemoguardrails import Guardrails, RailsConfig
from nemoguardrails.rails.llm.options import RailStatus, RailType
from pydantic import BaseModel, ConfigDict, Field


POLICY_VERSION = "1"
CONFIG_DIR = Path(__file__).resolve().parent / "config"

QUERY = {"type": "string", "maxLength": 1000, "pattern": r"\S"}
NOTICE = {"type": "string", "pattern": r"^\s*[0-9]{1,10}\s*$"}
DOCUMENT = {"type": "string", "pattern": r"(?i)^\s*(body|[0-9]{1,3})\s*$"}


def function_tool(name, required, **properties):
    return {
        "type": "function",
        "function": {
            "name": name,
            "parameters": {
                "type": "object",
                "properties": properties,
                "required": required,
                "additionalProperties": False,
            },
        },
    }


TOOLS_BY_AGENT = {
    "RESEARCH": [
        function_tool(
            "searchWeb", ["query"], query=QUERY,
            timeRange={"type": ["null", "string"], "pattern": r"(?i)^\s*(day|week|month|year)?\s*$"},
        ),
        function_tool(
            "readWebPage", ["url"],
            url={"type": "string", "maxLength": 2048, "pattern": r"(?i)^\s*https?://\S+\s*$"},
        ),
        function_tool("searchGitHub", ["query"], query=QUERY),
        function_tool(
            "readGitHubFile", ["repository", "path"],
            repository={"type": "string", "pattern": r"^\s*[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}\s*$"},
            path={
                "type": "string",
                "maxLength": 500,
                "pattern": r"^(?!.*(?:^|[/\\])\.\.(?:[/\\]|$))(?=.*[^/\\\s]).+$",
            },
            ref={"type": ["null", "string"], "pattern": r"^(?!.*\.\.)\s*[A-Za-z0-9_./-]{0,200}\s*$"},
        ),
    ],
    "BID": [
        function_tool("getBidNotice", ["bcIdx"], bcIdx=NOTICE),
        function_tool(
            "searchBidDocument", ["bcIdx", "docId", "keywords"], bcIdx=NOTICE, docId=DOCUMENT,
            keywords={"type": "string", "maxLength": 1000, "pattern": r"[^,，\s]"},
        ),
        function_tool(
            "readBidDocument", ["bcIdx", "docId", "offset"], bcIdx=NOTICE, docId=DOCUMENT,
            offset={"type": "integer"},
        ),
    ],
}


class ToolCall(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    runId: str = Field(min_length=1, max_length=64)
    agent: Literal["RESEARCH", "BID"]
    noticeId: str | None = Field(default=None, pattern=r"^[0-9]{1,10}$")
    tool: str = Field(min_length=1, max_length=64)
    arguments: dict[str, object]


class Decision(BaseModel):
    allow: bool
    policyVersion: str = POLICY_VERSION


def create_rails() -> Guardrails:
    return Guardrails(RailsConfig.from_path(str(CONFIG_DIR)), require_iorails=True)


async def evaluate(rails: Guardrails, call: ToolCall) -> Decision:
    message = {
        "role": "assistant",
        "content": None,
        "tool_calls": [{
            "id": f"call-{call.runId}",
            "type": "function",
            "function": {"name": call.tool, "arguments": json.dumps(call.arguments)},
        }],
    }
    result = await rails.check_async(
        [message], rail_types=[RailType.TOOL_CALL], tools=TOOLS_BY_AGENT[call.agent],
    )
    if result.status != RailStatus.PASSED:
        return Decision(allow=False)

    if call.agent == "BID":
        # The Java application binds the notice to the analysis request. The schema checked bcIdx's type.
        return Decision(allow=call.noticeId == call.arguments["bcIdx"].strip())
    return Decision(allow=True)


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    async with create_rails() as rails:
        app.state.rails = rails
        yield


app = FastAPI(lifespan=lifespan)


@app.post("/tool-check")
async def check_tool(call: ToolCall) -> Decision:
    return await evaluate(app.state.rails, call)
