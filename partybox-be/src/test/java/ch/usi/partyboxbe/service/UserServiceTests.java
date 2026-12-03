package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.exception.CardAlreadyRegisteredException;
import ch.usi.partyboxbe.exception.InvalidDeviceMessageException;
import ch.usi.partyboxbe.exception.UserNotFoundException;
import ch.usi.partyboxbe.model.User;
import ch.usi.partyboxbe.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UserServiceTests {

    @Mock UserRepository userRepository;
    @InjectMocks UserService userService;

    @Test
    void registerTrimsNamesAndNormalizesUid() {
        when(userRepository.existsByCardUid("04A1B2C3")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> withId(inv.getArgument(0), 7L));

        UserDto dto = userService.register("  Mario ", " Rossi", "04:a1:b2:c3");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getFirstName()).isEqualTo("Mario");
        assertThat(saved.getValue().getLastName()).isEqualTo("Rossi");
        assertThat(saved.getValue().getCardUid()).isEqualTo("04A1B2C3");
        assertThat(dto.id()).isEqualTo(7L);
        assertThat(dto.firstName()).isEqualTo("Mario");
    }

    @Test
    void registerRejectsAlreadyRegisteredCard() {
        when(userRepository.existsByCardUid("04A1B2C3")).thenReturn(true);

        assertThatThrownBy(() -> userService.register("Mario", "Rossi", "04A1B2C3"))
                .isInstanceOf(CardAlreadyRegisteredException.class);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void registerTurnsConcurrentDuplicateIntoDomainException() {
        DataIntegrityViolationException race = new DataIntegrityViolationException("Duplicate entry");
        when(userRepository.existsByCardUid("04A1B2C3")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(race);

        assertThatThrownBy(() -> userService.register("Mario", "Rossi", "04A1B2C3"))
                .isInstanceOf(CardAlreadyRegisteredException.class)
                .hasCause(race);
    }

    @Test
    void registerRejectsInvalidUidWithoutTouchingTheDb() {
        assertThatThrownBy(() -> userService.register("Mario", "Rossi", "nope"))
                .isInstanceOf(InvalidDeviceMessageException.class);
        verifyNoInteractions(userRepository);
    }

    @Test
    void findByCardNormalizesUid() {
        User user = withId(new User("Mario", "Rossi", "04A1B2C3"), 7L);
        when(userRepository.findByCardUid("04A1B2C3")).thenReturn(Optional.of(user));

        assertThat(userService.findByCard("04 a1 b2 c3")).get().extracting(UserDto::id).isEqualTo(7L);
    }

    @Test
    void findByCardReturnsEmptyForUnknownCard() {
        when(userRepository.findByCardUid("04A1B2C3")).thenReturn(Optional.empty());

        assertThat(userService.findByCard("04A1B2C3")).isEmpty();
    }

    @Test
    void getByIdReturnsUser() {
        when(userRepository.findById(7L)).thenReturn(Optional.of(withId(new User("Mario", "Rossi", "04A1B2C3"), 7L)));

        assertThat(userService.getById(7L).lastName()).isEqualTo("Rossi");
    }

    @Test
    void getByIdThrowsForMissingUser() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getById(99L))
                .isInstanceOf(UserNotFoundException.class)
                .hasMessageContaining("99");
    }

    private static User withId(User user, long id) {
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
