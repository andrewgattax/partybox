package ch.usi.partyboxbe;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.config.SchedulingConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.TaskScheduler;

/*
 * @DirtiesContext: ogni contesto si connette a MQTT con lo stesso client id e agli stessi topic;
 * più contesti vivi insieme (cache dei test) gestirebbero gli stessi messaggi due volte.
 */
@SpringBootTest
@DirtiesContext
class PartyboxBeApplicationTests {

    @Autowired ApplicationContext context;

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
}
