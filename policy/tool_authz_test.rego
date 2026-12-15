package research_agent.tool_authz_test

import rego.v1

import data.research_agent.tool_authz.decision

test_research_tools_allowed if {
	every call in [
		{"tool": "searchWeb", "arguments": {"query": "Spring AI", "timeRange": null}},
		{"tool": "readWebPage", "arguments": {"url": "https://example.com/docs"}},
		{"tool": "searchGitHub", "arguments": {"query": "spring-ai"}},
		{"tool": "readGitHubFile", "arguments": {"repository": "spring-projects/spring-ai", "path": "README.md"}},
	] {
		payload := object.union(call, {"agent": "RESEARCH"})
		result := decision with input as payload
		result == {"allow": true, "policyVersion": "1"}
	}
}

test_invalid_research_calls_denied if {
	every call in [
		{"tool": "unregistered", "arguments": {}},
		{"tool": "searchWeb", "arguments": {"query": " ", "timeRange": null}},
		{"tool": "searchWeb", "arguments": {"query": "Spring AI", "timeRange": "decade"}},
		{"tool": "readWebPage", "arguments": {"url": "file:///document.txt"}},
		{"tool": "readGitHubFile", "arguments": {"repository": "owner/project", "path": "docs/../file"}},
		{"tool": "readGitHubFile", "arguments": {"repository": "owner/project", "path": "README.md", "ref": 42}},
	] {
		payload := object.union(call, {"agent": "RESEARCH"})
		result := decision with input as payload
		result.allow == false
	}
}

test_bid_tools_allowed_for_bound_notice if {
	every call in [
		{"tool": "getBidNotice", "arguments": {"bcIdx": "102"}},
		{"tool": "searchBidDocument", "arguments": {"bcIdx": "102", "docId": "body", "keywords": "AI"}},
		{"tool": "readBidDocument", "arguments": {"bcIdx": "102", "docId": "1", "offset": 0}},
	] {
		payload := object.union(call, {"agent": "BID", "noticeId": "102"})
		result := decision with input as payload
		result.allow
	}
}

test_bid_policy_denies_wrong_scope_or_arguments if {
	every payload in [
		{"agent": "BID", "noticeId": "102", "tool": "getBidNotice", "arguments": {"bcIdx": "103"}},
		{"agent": "RESEARCH", "noticeId": "102", "tool": "getBidNotice", "arguments": {"bcIdx": "102"}},
		{"agent": "BID", "tool": "getBidNotice", "arguments": {"bcIdx": "102"}},
		{"agent": "BID", "noticeId": "102", "tool": "readBidDocument", "arguments": {"bcIdx": "102", "docId": "1", "offset": -1}},
		{"agent": "BID", "noticeId": "102", "tool": "readBidDocument", "arguments": {"bcIdx": "102", "docId": "0", "offset": 0.5}},
		{"agent": "BID", "noticeId": "102", "tool": "searchBidDocument", "arguments": {"bcIdx": "102", "docId": "body", "keywords": ", ，"}},
	] {
		result := decision with input as payload
		result.allow == false
	}
}

test_undefined_call_denied if {
	result := decision with input as {}
	result.allow == false
}
