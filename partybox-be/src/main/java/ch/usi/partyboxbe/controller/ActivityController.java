package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.dto.api.ActivityDto;
import ch.usi.partyboxbe.service.ActivityService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activity")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityService activityService;

    @GetMapping
    public ActivityDto recent(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return activityService.recent(limit);
    }
}
