package ch.usi.partyboxbe.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.usi.partyboxbe.dto.api.OverrideDto;
import ch.usi.partyboxbe.dto.api.RegistrationDto;
import ch.usi.partyboxbe.dto.api.UserSummaryDto;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.exception.UserNotFoundException;
import ch.usi.partyboxbe.service.AdminService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({UsersController.class, MeasurementsController.class})
class AdminControllerTests {

    static final Instant NOW = Instant.parse("2026-12-04T20:00:00Z");

    @Autowired MockMvc mvc;
    @MockitoBean AdminService adminService;

    @Test
    void listOmitsBestWhenUserHasNoMeasurements() throws Exception {
        when(adminService.listUsers()).thenReturn(List.of(
                new UserSummaryDto(1, "Mario", "Rossi", "04A1B2C3", NOW, 2, 0.69, 32, 0.85, 40),
                new UserSummaryDto(2, "Luigi", "Verdi", "04A1B2C4", NOW, 0, null, null, null, null)));

        mvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].user_id").value(1))
                .andExpect(jsonPath("$[0].card_uid").value("04A1B2C3"))
                .andExpect(jsonPath("$[0].best_mg_l").value(0.69))
                .andExpect(jsonPath("$[0].measurements_count").value(2))
                .andExpect(jsonPath("$[1].best_mg_l").doesNotExist())
                .andExpect(jsonPath("$[1].best_percent").doesNotExist())
                .andExpect(jsonPath("$[0].override_mg_l").value(0.85))
                .andExpect(jsonPath("$[0].override_percent").value(40))
                .andExpect(jsonPath("$[1].override_mg_l").doesNotExist());
    }

    @Test
    void patchUpdatesName() throws Exception {
        when(adminService.updateUser(1, "Marco", "Bianchi")).thenReturn(new RegistrationDto(1, "Marco", "Bianchi", "04A1B2C3", NOW));

        mvc.perform(patch("/api/users/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"first_name\": \"Marco\", \"last_name\": \"Bianchi\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first_name").value("Marco"));
    }

    @Test
    void patchValidatesNames() throws Exception {
        mvc.perform(patch("/api/users/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"first_name\": \"\", \"last_name\": \"Bianchi\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"));
        verifyNoInteractions(adminService);
    }

    @Test
    void patchOfMissingUserIs404() throws Exception {
        when(adminService.updateUser(9, "A", "B")).thenThrow(new UserNotFoundException(9));

        mvc.perform(patch("/api/users/9").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"first_name\": \"A\", \"last_name\": \"B\"}"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void deletesAreNoContent() throws Exception {
        mvc.perform(delete("/api/users/1")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/users")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/measurements")).andExpect(status().isNoContent());

        verify(adminService).deleteUser(1);
        verify(adminService).deleteAllUsers();
        verify(adminService).deleteAllMeasurements();
    }

    @Test
    void deleteWhileBusyIsConflict() throws Exception {
        doThrow(new SystemBusyException("Impossibile azzerare le misure: è in corso una misura"))
                .when(adminService).deleteAllMeasurements();

        mvc.perform(delete("/api/measurements"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("system_busy"));
    }

    @Test
    void putSetsOverride() throws Exception {
        when(adminService.setOverride(1, 0.85)).thenReturn(new OverrideDto(1, 0.85, 40, NOW));

        mvc.perform(put("/api/users/1/override").contentType(MediaType.APPLICATION_JSON).content("{\"mg_l\": 0.85}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(1))
                .andExpect(jsonPath("$.mg_l").value(0.85))
                .andExpect(jsonPath("$.percent").value(40))
                .andExpect(jsonPath("$.updated_at").value("2026-12-04T20:00:00Z"));
    }

    @Test
    void putValidatesOverride() throws Exception {
        for (String body : new String[] {"{}", "{\"mg_l\": -0.01}", "{\"mg_l\": 2.07}", "{\"mg_l\": 0.123}"}) {
            mvc.perform(put("/api/users/1/override").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("validation_failed"));
        }
        verifyNoInteractions(adminService);
    }

    @Test
    void overrideOfMissingUserIs404() throws Exception {
        when(adminService.setOverride(9, 0.5)).thenThrow(new UserNotFoundException(9));

        mvc.perform(put("/api/users/9/override").contentType(MediaType.APPLICATION_JSON).content("{\"mg_l\": 0.5}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteClearsOverride() throws Exception {
        mvc.perform(delete("/api/users/1/override")).andExpect(status().isNoContent());
        verify(adminService).clearOverride(1);
    }
}
