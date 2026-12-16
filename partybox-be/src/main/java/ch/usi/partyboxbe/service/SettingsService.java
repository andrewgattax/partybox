package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.api.SettingsDto;
import ch.usi.partyboxbe.event.SettingsChangedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Impostazioni della serata, solo in memoria: al riavvio del BE tornano al default di
 * {@code partybox.takeover.enabled}. Per ora c'è solo l'annuncio del nuovo primo sul TV
 * ({@code takeover_enabled}), che l'operatore accende a un certo punto della festa.
 */
@Slf4j
@Service
public class SettingsService {

    private final ApplicationEventPublisher events;
    private boolean takeoverEnabled;

    public SettingsService(
            ApplicationEventPublisher events, @Value("${partybox.takeover.enabled:false}") boolean takeoverEnabled) {
        this.events = events;
        this.takeoverEnabled = takeoverEnabled;
    }

    public synchronized SettingsDto current() {
        return new SettingsDto(takeoverEnabled);
    }

    /** Pubblica {@link SettingsChangedEvent} solo se il valore cambia davvero. */
    public SettingsDto setTakeoverEnabled(boolean enabled) {
        SettingsDto next;
        synchronized (this) {
            if (takeoverEnabled == enabled) {
                return current();
            }
            takeoverEnabled = enabled;
            next = current();
        }
        log.info("[SETTINGS] Annuncio del nuovo primo {}", enabled ? "attivato" : "disattivato");
        events.publishEvent(new SettingsChangedEvent(next));
        return next;
    }
}
