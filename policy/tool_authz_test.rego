package research_agent.tool_authz_test

import rego.v1

import data.research_agent.tool_authz.decision

test_research_tools_allowed if {
	every call in [
		{"tool": "searchWeb", "payload": {"query": "Spring AI", "timeRange": null}},
		{"tool": "readWebPage", "payload": {"url": "https://example.com/docs"}},
		{"tool": "searchGitHub", "payload": {"query": "spring-ai"}},
		{"tool": "readGitHubFile", "payload": {"repository": "spring-projects/spring-ai", "path": "README.md"}},
	] {
		payload := object.union(call, {"agent": "RESEARCH", "hook": "toolCallRequest", "toolCallId": "call-1"})
		result := decision with input as payload
		result == {"allow": true, "policyVersion": "2"}
	}
}

test_invalid_research_calls_denied if {
	every call in [
		{"tool": "unregistered", "payload": {}},
		{"tool": "searchWeb", "payload": {"query": " ", "timeRange": null}},
		{"tool": "searchWeb", "payload": {"query": "Spring AI", "timeRange": "decade"}},
		{"tool": "readWebPage", "payload": {"url": "file:///document.txt"}},
		{"tool": "readGitHubFile", "payload": {"repository": "owner/project", "path": "docs/../file"}},
		{"tool": "readGitHubFile", "payload": {"repository": "owner/project", "path": "README.md", "ref": 42}},
	] {
		payload := object.union(call, {"agent": "RESEARCH", "hook": "toolCallRequest", "toolCallId": "call-1"})
		result := decision with input as payload
		result.allow == false
	}
}

test_bid_tools_allowed_for_bound_notice if {
	every call in [
		{"tool": "getBidNotice", "payload": {"bcIdx": "102"}},
		{"tool": "searchBidDocument", "payload": {"bcIdx": "102", "docId": "body", "keywords": "AI"}},
		{"tool": "readBidDocument", "payload": {"bcIdx": "102", "docId": "1", "offset": 0}},
	] {
		payload := object.union(call, {"agent": "BID", "noticeId": "102", "hook": "toolCallRequest", "toolCallId": "call-1"})
		result := decision with input as payload
		result.allow
	}
}

test_bid_policy_denies_wrong_scope_or_arguments if {
	every call in [
		{"agent": "BID", "noticeId": "102", "tool": "getBidNotice", "payload": {"bcIdx": "103"}},
		{"agent": "RESEARCH", "noticeId": "102", "tool": "getBidNotice", "payload": {"bcIdx": "102"}},
		{"agent": "BID", "tool": "getBidNotice", "payload": {"bcIdx": "102"}},
		{"agent": "BID", "noticeId": "102", "tool": "readBidDocument", "payload": {"bcIdx": "102", "docId": "1", "offset": -1}},
		{"agent": "BID", "noticeId": "102", "tool": "readBidDocument", "payload": {"bcIdx": "102", "docId": "0", "offset": 0.5}},
		{"agent": "BID", "noticeId": "102", "tool": "searchBidDocument", "payload": {"bcIdx": "102", "docId": "body", "keywords": ", ，"}},
	] {
		payload := object.union(call, {"hook": "toolCallRequest", "toolCallId": "call-1"})
		result := decision with input as payload
		result.allow == false
	}
}

test_undefined_call_denied if {
	result := decision with input as {}
	result.allow == false
}

# A synthetic value in a recognized credential format exercises the deny rule.
synthetic_credential := "ghp_unitTestPlaceholder000000000000"

test_user_message_allows_normal_input if {
	result := decision with input as {"hook": "userMessage", "agent": "RESEARCH", "payload": "Spring AI 조사"}
	result.allow
}

test_user_message_denies_blank_or_sensitive_input if {
	every text in ["   ", synthetic_credential] {
		result := decision with input as {"hook": "userMessage", "agent": "RESEARCH", "payload": text}
		not result.allow
	}
}

test_tool_result_allows_clean_output_and_rejects_sensitive_evidence if {
	context := {"hook": "toolCallResult", "agent": "RESEARCH", "tool": "readWebPage", "toolCallId": "call-1"}
	payload := {"result": {"status": "OK", "data": {"text": "본문"}}, "sources": [], "observations": []}
	clean := object.union(context, {"payload": payload})
	sensitive := object.union(context, {"payload": object.union(payload, {"observations": [{"excerpt": synthetic_credential}]})})
	allowed := decision with input as clean
	denied := decision with input as sensitive
	allowed.allow
	not denied.allow
}

test_agent_response_scans_report_and_related_fields if {
	every item in [
		{"payload": {"reportMarkdown": "# 보고서"}, "expected": true},
		{"payload": {"reportMarkdown": synthetic_credential}, "expected": false},
		{"payload": {"reportMarkdown": "# 보고서", "sources": [{"title": synthetic_credential}]}, "expected": false},
		{"payload": {"reportMarkdown": ""}, "expected": false},
	] {
		context := {"hook": "agentResponse", "agent": "RESEARCH", "payload": item.payload}
		result := decision with input as context
		result.allow == item.expected
	}
}

test_unrecognized_hook_is_denied if {
	payload := {"hook": "unsupported", "agent": "RESEARCH", "tool": "searchWeb", "toolCallId": "call-1", "payload": {"query": "Spring AI"}}
	result := decision with input as payload
	not result.allow
}
