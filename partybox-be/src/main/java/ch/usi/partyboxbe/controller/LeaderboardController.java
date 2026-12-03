package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.dto.api.LeaderboardDto;
import ch.usi.partyboxbe.service.LeaderboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/leaderboard")
@RequiredArgsConstructor
public class LeaderboardController {

    private final LeaderboardService leaderboardService;

    @GetMapping
    public LeaderboardDto getLeaderboard() {
        return leaderboardService.getLeaderboard();
    }
}
