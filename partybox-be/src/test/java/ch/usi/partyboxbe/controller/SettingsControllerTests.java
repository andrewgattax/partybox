package ch.usi.partyboxbe.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.usi.partyboxbe.dto.api.SettingsDto;
import ch.usi.partyboxbe.service.SettingsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SettingsController.class)
class SettingsControllerTests {

    @Autowired MockMvc mvc;
    @MockitoBean SettingsService settingsService;

    @Test
    void getInSnakeCase() throws Exception {
        when(settingsService.current()).thenReturn(new SettingsDto(false));

        mvc.perform(get("/api/settings"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"takeover_enabled\": false}", JsonCompareMode.STRICT));
    }

    @Test
    void patchTogglesTakeover() throws Exception {
        when(settingsService.setTakeoverEnabled(true)).thenReturn(new SettingsDto(true));

        mvc.perform(patch("/api/settings").contentType(MediaType.APPLICATION_JSON).content("{\"takeover_enabled\": true}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"takeover_enabled\": true}", JsonCompareMode.STRICT));
    }

    @Test
    void patchWithoutValueIsRejected() throws Exception {
        mvc.perform(patch("/api/settings").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"));
        verifyNoInteractions(settingsService);
    }
}
