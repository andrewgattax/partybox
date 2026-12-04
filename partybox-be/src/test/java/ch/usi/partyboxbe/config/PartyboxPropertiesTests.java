package ch.usi.partyboxbe.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Le property {@code partybox.*} si caricano e valori non validi bloccano l'avvio. */
class PartyboxPropertiesTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class)
            .withPropertyValues(
                    "partybox.signup.timeout=30s",
                    "partybox.signup.heartbeat=5s",
                    "partybox.signup.status-refresh=5s",
                    "partybox.measurement.timeout=15s",
                    "partybox.cors.allowed-origin-patterns=http://*:5173");

    @Test
    void bindsValidProperties() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            PartyboxProperties props = context.getBean(PartyboxProperties.class);
            assertThat(props.signup().timeout()).isEqualTo(Duration.ofSeconds(30));
            assertThat(props.signup().statusRefresh()).isEqualTo(Duration.ofSeconds(5));
            assertThat(props.measurement().timeout()).isEqualTo(Duration.ofSeconds(15));
            assertThat(props.cors().allowedOriginPatterns()).containsExactly("http://*:5173");
        });
    }

    @Test
    void rejectsZeroTimeout() {
        runner.withPropertyValues("partybox.signup.timeout=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsTooFrequentSignupRefresh() {
        runner.withPropertyValues("partybox.signup.status-refresh=100ms")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsUnparseableDuration() {
        runner.withPropertyValues("partybox.measurement.timeout=presto")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsMissingSection() {
        new ApplicationContextRunner()
                .withUserConfiguration(PropertiesConfig.class)
                .withPropertyValues("partybox.signup.timeout=30s",
                    "partybox.signup.heartbeat=5s", "partybox.measurement.timeout=15s")
                .run(context -> assertThat(context).hasFailed());
    }
}
