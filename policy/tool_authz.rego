package research_agent.tool_authz

import rego.v1

# Bump when the policy changes so enforcement logs identify the evaluated revision.
decision := {"allow": allow, "policyVersion": "1"}

default allow := false

args := input.arguments

allow if {
	input.agent == "RESEARCH"
	input.tool == "searchWeb"
	nonblank(args.query, 1000)
	valid_time_range(object.get(args, "timeRange", null))
}

allow if {
	input.agent == "RESEARCH"
	input.tool == "searchGitHub"
	nonblank(args.query, 1000)
}

allow if {
	input.agent == "RESEARCH"
	input.tool == "readWebPage"
	nonblank(args.url, 2048)
	regex.match("(?i)^https?://[^[:space:]]+$", trim_space(args.url))
}

allow if {
	input.agent == "RESEARCH"
	input.tool == "readGitHubFile"
	regex.match("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$", trim_space(args.repository))
	nonblank(args.path, 500)
	path := replace(trim_space(args.path), "\\", "/")
	regex.match("[^/]", path)
	not ".." in split(path, "/")
	valid_ref(object.get(args, "ref", null))
}

allow if {
	input.tool == "getBidNotice"
	in_scope_notice
}

allow if {
	input.tool == "searchBidDocument"
	in_scope_notice
	valid_doc_id
	nonblank(args.keywords, 1000)
	regex.match("[^,，[:space:]]", args.keywords)
}

allow if {
	input.tool == "readBidDocument"
	in_scope_notice
	valid_doc_id
	offset := object.get(args, "offset", 0)
	is_number(offset)
	offset >= 0
	offset == floor(offset)
}

in_scope_notice if {
	input.agent == "BID"
	regex.match("^[0-9]{1,10}$", input.noticeId)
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
