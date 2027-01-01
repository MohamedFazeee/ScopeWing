package com.scopewing.controller;

import com.scopewing.dto.SavedScreenDto;
import com.scopewing.dto.SavedScreenRequest;
import com.scopewing.dto.ScreenerPresetDto;
import com.scopewing.dto.ScreenerRunRequest;
import com.scopewing.dto.ScreenerRunResponse;
import com.scopewing.service.ScreenerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/screener")
public class ScreenerController {

    private final ScreenerService screenerService;

    public ScreenerController(ScreenerService screenerService) {
        this.screenerService = screenerService;
    }

    @PostMapping("/run")
    public ScreenerRunResponse run(@Valid @RequestBody ScreenerRunRequest request) {
        return screenerService.run(request.query());
    }

    @GetMapping("/presets")
    public List<ScreenerPresetDto> presets() {
        return screenerService.presets();
    }

    @GetMapping("/saved")
    public List<SavedScreenDto> listSaved(Authentication authentication) {
        return screenerService.listSaved(authentication.getName());
    }

    @PostMapping("/saved")
    @ResponseStatus(HttpStatus.CREATED)
    public SavedScreenDto save(
            Authentication authentication,
            @Valid @RequestBody SavedScreenRequest request
    ) {
        return screenerService.save(authentication.getName(), request.name(), request.queryText());
    }

    @DeleteMapping("/saved/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSaved(Authentication authentication, @PathVariable long id) {
        screenerService.deleteSaved(authentication.getName(), id);
    }
}
