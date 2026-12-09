package com.example.research.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResearchRequest(
        @NotBlank(message = "query는 비어 있을 수 없습니다.")
        @Size(max = 2000, message = "query는 2000자 이하여야 합니다.")
        String query) {
}
