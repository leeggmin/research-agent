package com.example.research.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.research.agent.ResearchAgent;
import com.example.research.agent.TooManyConcurrentRunsException;
import com.example.research.dto.ResearchRequest;
import com.example.research.dto.ResearchResponse;
import com.example.research.state.ResearchRunRepository;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/research")
public class ResearchController {

    private final ResearchAgent agent;
    private final ResearchRunRepository repository;

    public ResearchController(ResearchAgent agent, ResearchRunRepository repository) {
        this.agent = agent;
        this.repository = repository;
    }

    @PostMapping
    public ResearchResponse research(@Valid @RequestBody ResearchRequest request) {
        return agent.research(request.query());
    }

    @GetMapping("/{runId}")
    public ResponseEntity<ResearchResponse> findRun(@PathVariable String runId) {
        return ResponseEntity.of(repository.findById(runId));
    }

    @ExceptionHandler(TooManyConcurrentRunsException.class)
    ProblemDetail handleTooManyRuns(TooManyConcurrentRunsException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }
}
