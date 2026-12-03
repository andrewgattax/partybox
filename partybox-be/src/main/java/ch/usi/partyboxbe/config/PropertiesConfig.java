package ch.usi.partyboxbe.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PartyboxProperties.class)
public class PropertiesConfig {
}
