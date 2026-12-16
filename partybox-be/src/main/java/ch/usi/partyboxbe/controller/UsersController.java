package ch.usi.partyboxbe.controller;

import ch.usi.partyboxbe.dto.api.OverrideDto;
import ch.usi.partyboxbe.dto.api.OverrideRequest;
import ch.usi.partyboxbe.dto.api.RegistrationDto;
import ch.usi.partyboxbe.dto.api.UserSummaryDto;
import ch.usi.partyboxbe.dto.api.UserUpdateRequest;
import ch.usi.partyboxbe.service.AdminService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Gestione utenti dalla dashboard (PROJECT_SPECS §5b). */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UsersController {

    private final AdminService adminService;

    @GetMapping
    public List<UserSummaryDto> list() {
        return adminService.listUsers();
    }

    @PatchMapping("/{id}")
    public RegistrationDto update(@PathVariable long id, @Valid @RequestBody UserUpdateRequest request) {
        return adminService.updateUser(id, request.firstName(), request.lastName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        adminService.deleteUser(id);
    }

    /** Valore imposto alle prossime misure dell'utente (mock del sensore). */
    @PutMapping("/{id}/override")
    public OverrideDto setOverride(@PathVariable long id, @Valid @RequestBody OverrideRequest request) {
        return adminService.setOverride(id, request.mgL().doubleValue());
    }

    @DeleteMapping("/{id}/override")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearOverride(@PathVariable long id) {
        adminService.clearOverride(id);
    }

    /** Elimina tutti gli utenti e le loro misure. */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll() {
        adminService.deleteAllUsers();
    }
}
