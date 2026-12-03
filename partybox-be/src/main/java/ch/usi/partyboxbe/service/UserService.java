package ch.usi.partyboxbe.service;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.exception.CardAlreadyRegisteredException;
import ch.usi.partyboxbe.exception.UserNotFoundException;
import ch.usi.partyboxbe.model.CardUid;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.UserRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registrazione e ricerca degli utenti. I nomi arrivano già validati dal DTO di richiesta
 * ({@code @PersonName}); lo UID arriva grezzo dal lettore e viene normalizzato qui.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;

    /**
     * Crea un utente associato alla card.
     *
     * @throws ch.usi.partyboxbe.exception.InvalidDeviceMessageException se lo UID non è valido
     * @throws CardAlreadyRegisteredException se la card è già associata a un utente
     */
    @Transactional
    public UserDto register(String firstName, String lastName, String rawUid) {
        CardUid uid = CardUid.of(rawUid);
        if (userRepository.existsByCardUid(uid.value())) {
            log.info("[USER] Card {} già registrata", uid);
            throw new CardAlreadyRegisteredException();
        }
        try {
            User user = userRepository.saveAndFlush(new User(firstName.trim(), lastName.trim(), uid.value()));
            log.info("[USER] Registrato utente {} con card {}", user.getId(), uid);
            return UserDto.from(user);
        } catch (DataIntegrityViolationException e) {
            // due registrazioni concorrenti della stessa card: il vincolo UNIQUE decide
            log.info("[USER] Card {} registrata in concorrenza", uid);
            throw new CardAlreadyRegisteredException(e);
        }
    }

    /**
     * Cerca l'utente associato alla card (login).
     *
     * @throws ch.usi.partyboxbe.exception.InvalidDeviceMessageException se lo UID non è valido
     */
    public Optional<UserDto> findByCard(String rawUid) {
        CardUid uid = CardUid.of(rawUid);
        return userRepository.findByCardUid(uid.value()).map(UserDto::from);
    }

    /** @throws UserNotFoundException se l'utente non esiste */
    public UserDto getById(long id) {
        return userRepository.findById(id)
                .map(UserDto::from)
                .orElseThrow(() -> new UserNotFoundException(id));
    }
}
