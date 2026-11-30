package com.repointelligence.agent.api;

import com.repointelligence.agent.domain.InvestigationType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @param provider preferred AI provider (optional; the configured routing applies when absent or unavailable) */
public record StartInvestigationRequestDTO(@NotNull InvestigationType type, @Size(max = 50) String provider) {
}
