package com.scopewing.controller;

import com.scopewing.dto.AnalyzeRequest;
import com.scopewing.dto.AnalyzeResponse;
import com.scopewing.service.AnalysisOrchestratorService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.Authentication;

@RestController
@RequestMapping("/api")
public class AnalysisController {

    private final AnalysisOrchestratorService orchestratorService;

    public AnalysisController(AnalysisOrchestratorService orchestratorService) {
        this.orchestratorService = orchestratorService;
    }

    @PostMapping("/analyze")
    public ResponseEntity<AnalyzeResponse> analyze(
            @Valid @RequestBody AnalyzeRequest request, Authentication authentication
    ) {
        AnalyzeResponse response = orchestratorService.analyze(request, authentication.getName());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/reports/{id}")
    public ResponseEntity<AnalyzeResponse> getReport(@PathVariable String id, Authentication authentication) {
        return orchestratorService.getReport(id, authentication.getName())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/reports")
    public ResponseEntity<java.util.List<com.scopewing.dto.ReportSummaryDto>> getReports(
            Authentication authentication
    ) {
        return ResponseEntity.ok(orchestratorService.getReports(authentication.getName()));
    }
}
