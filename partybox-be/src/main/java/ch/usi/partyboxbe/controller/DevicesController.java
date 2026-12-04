package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.dto.api.DevicesDto;
import ch.usi.partyboxbe.service.DevicePresenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/devices")
@RequiredArgsConstructor
public class DevicesController {

    private final DevicePresenceService presenceService;

    @GetMapping
    public DevicesDto devices() {
        return presenceService.snapshot();
    }
}
