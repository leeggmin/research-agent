package research_agent.tool_authz

import rego.v1

# Bump when the policy changes so enforcement logs identify the evaluated revision.
decision := {"allow": allow, "policyVersion": "2"}

default allow := false

args := input.payload

tools_by_agent := {
	"RESEARCH": {"searchWeb", "searchGitHub", "readWebPage", "readGitHubFile"},
	"BID": {"getBidNotice", "searchBidDocument", "readBidDocument"},
}

# Detect a small set of recognizable credential formats across nested content.
secret_pattern := `\b(sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{16,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[A-Z0-9]{16})\b|(?i:\bBearer[ \t]+[A-Za-z0-9._~+/-]{12,}={0,2})`

allow if {
	input.hook == "userMessage"
	valid_scope
	nonblank(input.payload, 8000)
	not contains_secret(input.payload)
}

allow if {
	input.hook == "toolCallRequest"
	valid_tool_event
	tool_request_allowed
	not contains_secret(input.payload)
}

allow if {
	input.hook == "toolCallResult"
	valid_tool_event
	input.payload.result.status in {"OK", "ERROR"}
	is_array(input.payload.sources)
	is_array(input.payload.observations)
	not contains_secret(input.payload)
}

allow if {
	input.hook == "agentResponse"
	valid_scope
	nonblank(input.payload.reportMarkdown, 200000)
	not contains_secret(input.payload)
}

valid_tool_event if {
	valid_scope
	input.tool in tools_by_agent[input.agent]
	nonblank(input.toolCallId, 64)
}

valid_scope if {
	input.agent == "RESEARCH"
	object.get(input, "noticeId", null) == null
}

valid_scope if {
	input.agent == "BID"
	regex.match("^[0-9]{1,10}$", input.noticeId)
}

contains_secret(value) if {
	some text
	walk(value, [_, text])
	is_string(text)
	regex.match(secret_pattern, text)
}

tool_request_allowed if {
	input.tool == "searchWeb"
	nonblank(args.query, 1000)
	valid_time_range(object.get(args, "timeRange", null))
}

tool_request_allowed if {
	input.tool == "searchGitHub"
	nonblank(args.query, 1000)
}

tool_request_allowed if {
	input.tool == "readWebPage"
	nonblank(args.url, 2048)
	regex.match("(?i)^https?://[^[:space:]]+$", trim_space(args.url))
}

tool_request_allowed if {
	input.tool == "readGitHubFile"
	regex.match("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$", trim_space(args.repository))
	nonblank(args.path, 500)
	path := replace(trim_space(args.path), "\\", "/")
	regex.match("[^/]", path)
	not ".." in split(path, "/")
	valid_ref(object.get(args, "ref", null))
}

tool_request_allowed if {
	input.tool == "getBidNotice"
	in_scope_notice
}

tool_request_allowed if {
	input.tool == "searchBidDocument"
	in_scope_notice
	valid_doc_id
	nonblank(args.keywords, 1000)
	regex.match("[^,，[:space:]]", args.keywords)
}

tool_request_allowed if {
	input.tool == "readBidDocument"
	in_scope_notice
	valid_doc_id
	offset := object.get(args, "offset", 0)
	is_number(offset)
	offset >= 0
	offset == floor(offset)
}

in_scope_notice if {
	input.noticeId == trim_space(args.bcIdx)
}

valid_doc_id if {
	regex.match("^(body|[0-9]{1,3})$", lower(trim_space(args.docId)))
}

nonblank(value, max_length) if {
	is_string(value)
	count(value) <= max_length
	trim_space(value) != ""
}

valid_time_range(value) if value == null

valid_time_range(value) if {
	lower(trim_space(value)) in {"", "day", "week", "month", "year"}
}

valid_ref(value) if value == null

valid_ref(value) if {
	ref := trim_space(value)
	regex.match("^[A-Za-z0-9_./-]{0,200}$", ref)
	not contains(ref, "..")
}
