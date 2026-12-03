package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import ch.usi.partyboxbe.config.SchedulingConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.TaskScheduler;

/*
 * @DirtiesContext: ogni contesto si connette a MQTT con lo stesso client id e agli stessi topic;
 * più contesti vivi insieme (cache dei test) gestirebbero gli stessi messaggi due volte.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class PartyboxBeApplicationTests {

    @Autowired ApplicationContext context;
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;

    @Autowired
    @Qualifier(SchedulingConfig.TIMEOUT_SCHEDULER)
    TaskScheduler timeoutScheduler;

    @Test
    void contextLoads() {
    }

    @Test
    void timeoutSchedulerIsSeparateFromIntegrationScheduler() {
        assertThat(context.getBean("taskScheduler")).isNotSameAs(timeoutScheduler);
    }

    /** /actuator/health espone solo lo stato dei componenti: db e mqtt devono essere UP. */
    @Test
    void healthReportsDatabaseAndMqtt() throws Exception {
        JsonNode health = null;
        // l'adapter MQTT si connette in modo asincrono all'avvio
        for (int i = 0; i < 50; i++) {
            MvcResult result = mvc.perform(get("/actuator/health")).andReturn();
            health = json.readTree(result.getResponse().getContentAsString());
            if ("UP".equals(health.path("status").asString())) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(health.path("status").asString()).isEqualTo("UP");
        assertThat(health.path("components").path("db").path("status").asString()).isEqualTo("UP");
        assertThat(health.path("components").path("mqtt").path("status").asString()).isEqualTo("UP");
        assertThat(health.path("components").path("mqtt").has("details")).as("dettagli nascosti").isFalse();
    }
}
