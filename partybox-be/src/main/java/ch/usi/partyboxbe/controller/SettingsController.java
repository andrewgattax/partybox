package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.dto.api.SettingsDto;
import ch.usi.partyboxbe.dto.api.SettingsUpdateRequest;
import ch.usi.partyboxbe.service.SettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Impostazioni della serata dalla dashboard (PROJECT_SPECS §5b). */
@RestController
@RequestMapping("/api/settings")
@RequiredArgsConstructor
public class SettingsController {

    private final SettingsService settingsService;

    @GetMapping
    public SettingsDto get() {
        return settingsService.current();
    }

    @PatchMapping
    public SettingsDto update(@Valid @RequestBody SettingsUpdateRequest request) {
        return settingsService.setTakeoverEnabled(request.takeoverEnabled());
    }
}
