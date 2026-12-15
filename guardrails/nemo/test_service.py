import os
import unittest
from unittest.mock import patch

from service import ToolCall, create_rails, evaluate


class NeMoToolPolicyTest(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.enterContext(patch.dict(os.environ, {"DO_NOT_TRACK": "1"}))
        self.rails = await self.enterAsyncContext(create_rails())

    async def check(self, tool, arguments, *, agent="RESEARCH", notice_id=None):
        call = ToolCall(runId="unit-test", agent=agent, noticeId=notice_id, tool=tool, arguments=arguments)
        return (await evaluate(self.rails, call)).allow

    async def test_research_tools_accept_valid_arguments(self):
        calls = [
            ("searchWeb", {"query": "Spring AI", "timeRange": None}),
            ("readWebPage", {"url": "https://example.com/docs"}),
            ("searchGitHub", {"query": "spring-ai"}),
            ("readGitHubFile", {"repository": "spring-projects/spring-ai", "path": "README.md", "ref": None}),
        ]
        for tool, arguments in calls:
            with self.subTest(tool=tool):
                self.assertTrue(await self.check(tool, arguments))

    async def test_allowlist_and_schema_deny_invalid_calls(self):
        calls = [
            ("unregistered", {}),
            ("searchWeb", {"query": "Spring AI", "timeRange": "decade"}),
            ("searchWeb", {"query": 7}),
            ("searchWeb", {"query": "Spring AI", "approved": True}),
            ("readWebPage", {"url": "file:///document.txt"}),
            ("readGitHubFile", {"repository": "owner/project", "path": "docs/../file"}),
            ("getBidNotice", {"bcIdx": "102"}),
        ]
        for tool, arguments in calls:
            with self.subTest(tool=tool, arguments=arguments):
                self.assertFalse(await self.check(tool, arguments))

    async def test_bid_tools_accept_arguments_within_bound_notice(self):
        calls = [
            ("getBidNotice", {"bcIdx": "102"}),
            ("searchBidDocument", {"bcIdx": "102", "docId": "body", "keywords": "AI"}),
            ("readBidDocument", {"bcIdx": "102", "docId": "1", "offset": 0}),
        ]
        for tool, arguments in calls:
            with self.subTest(tool=tool):
                self.assertTrue(await self.check(tool, arguments, agent="BID", notice_id="102"))

    async def test_bid_tools_deny_other_or_unbound_notice(self):
        self.assertFalse(await self.check("getBidNotice", {"bcIdx": "103"}, agent="BID", notice_id="102"))
        self.assertFalse(await self.check("getBidNotice", {"bcIdx": "102"}, agent="BID"))

    async def test_cel_blocks_negative_offset(self):
        arguments = {"bcIdx": "102", "docId": "1", "offset": -1}
        self.assertFalse(await self.check("readBidDocument", arguments, agent="BID", notice_id="102"))
