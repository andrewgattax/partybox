package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.dto.api.StatusDto;
import ch.usi.partyboxbe.service.SystemStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/status")
@RequiredArgsConstructor
public class StatusController {

    private final SystemStateService stateService;

    @GetMapping
    public StatusDto getStatus() {
        return StatusDto.from(stateService.current());
    }
}
