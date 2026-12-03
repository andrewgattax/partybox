package ch.usi.partyboxbe.mqtt;

import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.annotation.ServiceActivator;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.channel.PublishSubscribeChannel;
import org.springframework.integration.mqtt.core.DefaultMqttPahoClientFactory;
import org.springframework.integration.mqtt.core.MqttPahoClientFactory;
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter;
import org.springframework.integration.mqtt.outbound.MqttPahoMessageHandler;
import org.springframework.integration.mqtt.support.DefaultPahoMessageConverter;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;

/**
 * Collegamento al broker MQTT con Spring Integration + Paho.
 *
 * <ul>
 *   <li>In ingresso: i messaggi dei topic {@link MqttProperties.Topics#inbound()} arrivano sul
 *       canale {@code mqttInboundChannel} e da lì a
 *       {@link ch.usi.partyboxbe.mqtt.inbound.MqttInboundDispatcher}.
 *   <li>In uscita: si pubblica tramite {@link ch.usi.partyboxbe.mqtt.outbound.DevicePublisher}
 *       (che usa {@link MqttGateway}); gli errori vanno su {@code mqttErrorChannel}.
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(MqttProperties.class)
public class MqttConfig {

    @Bean
    public MqttPahoClientFactory mqttClientFactory(MqttProperties props) {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setServerURIs(new String[] {props.brokerUrl()});
        options.setAutomaticReconnect(true);
        options.setCleanSession(true);
        options.setConnectionTimeout(10);

        DefaultMqttPahoClientFactory factory = new DefaultMqttPahoClientFactory();
        factory.setConnectionOptions(options);
        return factory;
    }

    // ---- Ingresso (Arduino → BE) ----

    @Bean
    public MessageChannel mqttInboundChannel() {
        return new PublishSubscribeChannel();
    }

    @Bean
    public MqttPahoMessageDrivenChannelAdapter mqttInboundAdapter(
            MqttPahoClientFactory factory, MqttProperties props, MessageChannel mqttInboundChannel) {
        var adapter = new MqttPahoMessageDrivenChannelAdapter(
                props.clientId() + "-in", factory, props.topics().inbound());
        adapter.setConverter(new DefaultPahoMessageConverter());
        adapter.setQos(props.qos());
        adapter.setCompletionTimeout(5000);
        adapter.setOutputChannel(mqttInboundChannel);
        return adapter;
    }

    // ---- Uscita (BE → Arduino) ----

    @Bean
    public MessageChannel mqttOutboundChannel() {
        return new DirectChannel();
    }

    @Bean
    public MessageChannel mqttErrorChannel() {
        return new PublishSubscribeChannel();
    }

    @Bean
    @ServiceActivator(inputChannel = "mqttOutboundChannel")
    public MessageHandler mqttOutboundHandler(MqttPahoClientFactory factory, MqttProperties props) {
        var handler = new MqttPahoMessageHandler(props.clientId() + "-out", factory);
        handler.setAsync(true);
        handler.setDefaultQos(props.qos());
        handler.setDefaultRetained(false);
        return handler;
    }
}
