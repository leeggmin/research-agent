package com.example.research.tool;

import java.time.Clock;

import org.springframework.stereotype.Component;

import com.example.research.config.ResearchProperties;
import com.example.research.service.GitHubService;
import com.example.research.service.WebPageReader;
import com.example.research.service.WebSearchService;
import com.example.research.state.ResearchRunState;

@Component
public class ResearchToolsFactory {

    private final WebSearchService webSearch;
    private final WebPageReader pageReader;
    private final GitHubService gitHub;
    private final ResearchProperties properties;
    private final Clock clock;
    private final ToolExecutor toolExecutor;

    public ResearchToolsFactory(WebSearchService webSearch, WebPageReader pageReader, GitHubService gitHub,
            ResearchProperties properties, Clock clock, ToolExecutor toolExecutor) {
        this.webSearch = webSearch;
        this.pageReader = pageReader;
        this.gitHub = gitHub;
        this.properties = properties;
        this.clock = clock;
        this.toolExecutor = toolExecutor;
    }

    public ResearchTools create(ResearchRunState state) {
        return new ResearchTools(state, webSearch, pageReader, gitHub, properties, clock, toolExecutor);
    }
}
