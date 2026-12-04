package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.service.AdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reset delle misure dalla dashboard (gli utenti restano). */
@RestController
@RequestMapping("/api/measurements")
@RequiredArgsConstructor
public class MeasurementsController {

    private final AdminService adminService;

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll() {
        adminService.deleteAllMeasurements();
    }
}
