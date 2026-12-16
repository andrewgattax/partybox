package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.api.RegistrationDto;
import ch.usi.partyboxbe.dto.api.UserSummaryDto;
import ch.usi.partyboxbe.event.DataChangedEvent;
import ch.usi.partyboxbe.event.DataChangedEvent.Scope;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.exception.UserNotFoundException;
import ch.usi.partyboxbe.model.SystemState;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.MeasurementRepository;
import ch.usi.partyboxbe.repository.UserRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestione dei dati dalla dashboard: elenco, modifica ed eliminazione degli utenti, reset.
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
    private final SystemStateService stateService;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public List<UserSummaryDto> listUsers() {
        return userRepository.findSummaries().stream().map(UserSummaryDto::from).toList();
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
     * Elimina l'utente e le sue misure.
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
        userRepository.deleteById(id);
        log.info("[ADMIN] Utente {} eliminato ({} misure)", id, removed);
        events.publishEvent(new DataChangedEvent(Scope.USERS));
    }

    /** Elimina tutti gli utenti e tutte le misure. @throws SystemBusyException se il sistema non è IDLE */
    public void deleteAllUsers() {
        requireIdle("eliminare le registrazioni");
        long measurements = measurementRepository.count();
        long users = userRepository.count();
        measurementRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
        log.warn("[ADMIN] Reset registrazioni: eliminati {} utenti e {} misure", users, measurements);
        events.publishEvent(new DataChangedEvent(Scope.USERS));
    }

    /** Elimina tutte le misure (gli utenti restano). @throws SystemBusyException se il sistema non è IDLE */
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
