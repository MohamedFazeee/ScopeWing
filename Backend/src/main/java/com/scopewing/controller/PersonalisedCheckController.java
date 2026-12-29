package com.scopewing.controller;

import com.scopewing.dto.PersonalisedCheckResponse;
import com.scopewing.service.PersonalisedCheckService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/personalised-check")
public class PersonalisedCheckController {

    private final PersonalisedCheckService personalisedCheckService;

    public PersonalisedCheckController(PersonalisedCheckService personalisedCheckService) {
        this.personalisedCheckService = personalisedCheckService;
    }

    @GetMapping
    public PersonalisedCheckResponse check(
            @RequestParam String symbol,
            Authentication authentication
    ) {
        return personalisedCheckService.check(authentication.getName(), symbol);
    }
}
