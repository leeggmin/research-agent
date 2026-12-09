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

    public ResearchToolsFactory(WebSearchService webSearch, WebPageReader pageReader, GitHubService gitHub,
            ResearchProperties properties, Clock clock) {
        this.webSearch = webSearch;
        this.pageReader = pageReader;
        this.gitHub = gitHub;
        this.properties = properties;
        this.clock = clock;
    }

    public ResearchTools create(ResearchRunState state) {
        return new ResearchTools(state, webSearch, pageReader, gitHub, properties, clock);
    }
}
