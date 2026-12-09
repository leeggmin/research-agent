package com.example.research.state;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.example.research.config.ResearchProperties;
import com.example.research.dto.ResearchResponse;

/** V1용 메모리 기반 실행 결과 저장소. 오래된 실행부터 제거한다. */
@Repository
public class ResearchRunRepository {

    private final Map<String, ResearchResponse> runs;

    public ResearchRunRepository(ResearchProperties properties) {
        int capacity = Math.max(1, properties.agent().maxStoredRuns());
        this.runs = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ResearchResponse> eldest) {
                return size() > capacity;
            }
        };
    }

    public synchronized void save(ResearchResponse response) {
        runs.put(response.runId(), response);
    }

    public synchronized Optional<ResearchResponse> findById(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }
}
