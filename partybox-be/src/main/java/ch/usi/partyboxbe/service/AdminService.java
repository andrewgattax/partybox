package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.api.OverrideDto;
import ch.usi.partyboxbe.dto.api.RegistrationDto;
import ch.usi.partyboxbe.dto.api.UserSummaryDto;
import ch.usi.partyboxbe.event.DataChangedEvent;
import ch.usi.partyboxbe.event.DataChangedEvent.Scope;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.exception.UserNotFoundException;
import ch.usi.partyboxbe.model.AlcoholScale;
import ch.usi.partyboxbe.model.MeasurementOverride;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.MeasurementOverrideRepository;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestione dei dati dalla dashboard: elenco, modifica ed eliminazione degli utenti, override delle
 * misure, reset.
 * Le eliminazioni sono rifiutate durante una misura o un signup (si toglierebbe l'utente o la
 * misura sotto i piedi al flusso in corso); a riposo ({@code IDLE}, {@code WARMUP}, {@code OFFLINE}) sono permesse. Ogni modifica pubblica {@link DataChangedEvent}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class AdminService {

    private final UserRepository userRepository;
    private final MeasurementRepository measurementRepository;
    private final MeasurementOverrideRepository overrideRepository;
    private final SystemStateService stateService;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public List<UserSummaryDto> listUsers() {
        Map<Long, Integer> overrides = overrideRepository.findAll().stream()
                .collect(Collectors.toMap(MeasurementOverride::getUserId, MeasurementOverride::getValueMv));
        return userRepository.findSummaries().stream()
                .map(row -> UserSummaryDto.from(row, overrides.get(row.userId())))
                .toList();
    }

    /**
     * Imposta (o cambia) il valore in mg/l con cui verranno salvate le prossime misure dell'utente, a
     * prescindere da quello letto da A2. Permesso anche durante una misura: vale per il risultato che arriva dopo.
     *
     * @throws UserNotFoundException se l'utente non esiste
     */
    public OverrideDto setOverride(long userId, double mgL) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        int valueMv = AlcoholScale.millivolts(mgL);
        MeasurementOverride override = overrideRepository.findById(userId)
                .orElseGet(() -> new MeasurementOverride(user, valueMv));
        override.setValueMv(valueMv);
        override = overrideRepository.saveAndFlush(override);
        log.info("[ADMIN] Override per l'utente {}: {} mg/l ({} mV)", userId, mgL, valueMv);
        events.publishEvent(new DataChangedEvent(Scope.USERS));
        return OverrideDto.from(override);
    }

    /**
     * Toglie l'override: le misure dell'utente tornano a usare il valore del sensore. Idempotente.
     *
     * @throws UserNotFoundException se l'utente non esiste
     */
    public void clearOverride(long userId) {
        if (!userRepository.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }
        if (overrideRepository.existsById(userId)) {
            overrideRepository.deleteById(userId);
            log.info("[ADMIN] Override tolto per l'utente {}", userId);
            events.publishEvent(new DataChangedEvent(Scope.USERS));
        }
    }

    /** @throws UserNotFoundException se l'utente non esiste */
    public RegistrationDto updateUser(long id, String firstName, String lastName) {
        User user = userRepository.findById(id).orElseThrow(() -> new UserNotFoundException(id));
        user.setFirstName(firstName.trim());
        user.setLastName(lastName.trim());
        log.info("[ADMIN] Utente {} rinominato in {} {}", id, user.getFirstName(), user.getLastName());
        events.publishEvent(new DataChangedEvent(Scope.USERS));
        return RegistrationDto.from(user);
    }

    /**
     * Elimina l'utente, le sue misure e il suo override.
     *
     * @throws UserNotFoundException se l'utente non esiste
     * @throws SystemBusyException se è in corso una misura o un signup
     */
    public void deleteUser(long id) {
        requireIdle("eliminare un utente");
        if (!userRepository.existsById(id)) {
            throw new UserNotFoundException(id);
        }
        int removed = measurementRepository.deleteByUserId(id);
        overrideRepository.deleteById(id);
        userRepository.deleteById(id);
        log.info("[ADMIN] Utente {} eliminato ({} misure)", id, removed);
        events.publishEvent(new DataChangedEvent(Scope.USERS));
    }

    /** Elimina tutti gli utenti, tutte le misure e gli override. @throws SystemBusyException se il sistema non è IDLE */
    public void deleteAllUsers() {
        requireIdle("eliminare le registrazioni");
        long measurements = measurementRepository.count();
        long users = userRepository.count();
        measurementRepository.deleteAllInBatch();
        overrideRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
        log.warn("[ADMIN] Reset registrazioni: eliminati {} utenti e {} misure", users, measurements);
        events.publishEvent(new DataChangedEvent(Scope.USERS));
    }

    /** Elimina tutte le misure (utenti e override restano). @throws SystemBusyException se il sistema non è IDLE */
    public void deleteAllMeasurements() {
        requireIdle("azzerare le misure");
        long measurements = measurementRepository.count();
        measurementRepository.deleteAllInBatch();
        log.warn("[ADMIN] Reset misure: eliminate {} misure", measurements);
        events.publishEvent(new DataChangedEvent(Scope.MEASUREMENTS));
    }

    private void requireIdle(String operation) {
        SystemState state = stateService.current();
        if (!state.isResting()) {
            String what = switch (state.phase()) {
                case SIGNUP -> "è in corso una registrazione";
                case MEASURING -> "è in corso una misura";
                case IDLE, WARMUP, OFFLINE -> "il sistema è occupato";
            };
            throw new SystemBusyException("Impossibile " + operation + ": " + what);
        }
    }
}
