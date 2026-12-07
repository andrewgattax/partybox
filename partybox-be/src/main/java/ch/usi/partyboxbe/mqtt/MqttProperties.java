package ch.usi.partyboxbe.mqtt;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configurazione MQTT ({@code partybox.mqtt.*} in application.yaml). */
@ConfigurationProperties(prefix = "partybox.mqtt")
public record MqttProperties(String brokerUrl, String clientId, int qos, Topics topics) {

    public record Topics(
            String nfcScan,
            String nfcSignup,
            String nfcStatus,
            String nfcFeedback,
            String measureRequest,
            String measureResult,
            String sensorStatus,
            String sensorFeedback,
            String nfcOnline,
            String sensorOnline) {

        /** Topic a cui il backend si iscrive (Arduino → BE). */
        public String[] inbound() {
            return new String[] {nfcScan, nfcSignup, measureResult, nfcOnline, sensorOnline};
        }
    }
}
