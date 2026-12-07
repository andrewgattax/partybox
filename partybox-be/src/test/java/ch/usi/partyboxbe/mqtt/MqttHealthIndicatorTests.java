package ch.usi.partyboxbe.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.integration.mqtt.event.MqttConnectionFailedEvent;
import org.springframework.integration.mqtt.event.MqttSubscribedEvent;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.integration.mqtt.outbound.MqttPahoMessageHandler;

class MqttHealthIndicatorTests {

    MqttPahoMessageDrivenChannelAdapter inbound = mock(MqttPahoMessageDrivenChannelAdapter.class);
    MqttPahoMessageHandler outbound = mock(MqttPahoMessageHandler.class);
    MqttHealthIndicator indicator;

    @BeforeEach
    void setUp() {
        var topics = new MqttProperties.Topics("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
        indicator = new MqttHealthIndicator(new MqttProperties("tcp://broker:1883", "test", 1, topics));
    }

    @Test
    void downUntilInboundAdapterSubscribes() {
        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);

        indicator.onSubscribed(new MqttSubscribedEvent(inbound, "connesso"));

        Health health = indicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("broker", "tcp://broker:1883");
    }

    @Test
    void connectionLostTurnsDownWithReason() {
        indicator.onSubscribed(new MqttSubscribedEvent(inbound, "connesso"));

        indicator.onConnectionFailed(new MqttConnectionFailedEvent(inbound, new RuntimeException("broker irraggiungibile")));

        Health health = indicator.health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("error", "broker irraggiungibile");
    }

    @Test
    void reconnectTurnsBackUp() {
        indicator.onConnectionFailed(new MqttConnectionFailedEvent(inbound, new RuntimeException("persa")));
        indicator.onSubscribed(new MqttSubscribedEvent(inbound, "riconnesso"));

        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void outboundClientEventsAreIgnored() {
        indicator.onSubscribed(new MqttSubscribedEvent(inbound, "connesso"));

        indicator.onConnectionFailed(new MqttConnectionFailedEvent(outbound, new RuntimeException("publish fallito")));

        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }
}
