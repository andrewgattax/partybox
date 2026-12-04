package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.usi.partyboxbe.dto.UserDto;
import ch.usi.partyboxbe.dto.api.SignupTicket;
import ch.usi.partyboxbe.dto.mqtt.NfcSignupMessage;
import ch.usi.partyboxbe.event.SignupCancelledEvent;
import ch.usi.partyboxbe.event.SignupCompletedEvent;
import ch.usi.partyboxbe.event.SignupExpiredEvent;
import ch.usi.partyboxbe.event.SignupFailedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
import ch.usi.partyboxbe.exception.CardAlreadyRegisteredException;
import ch.usi.partyboxbe.exception.InvalidDeviceMessageException;
import ch.usi.partyboxbe.exception.StaleRequestException;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.model.SystemState;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class SignupServiceTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");
    static final UUID REQUEST_ID = UUID.randomUUID();
    static final SystemState SIGNUP = SystemState.signup(REQUEST_ID, "Mario Rossi", NOW.plusSeconds(30));
    static final UserDto MARIO = new UserDto(43, "Mario", "Rossi", NOW);

    SystemStateService stateService;
    UserService userService;
    List<Object> events;
    SignupService service;

    @BeforeEach
    void setUp() {
        stateService = mock(SystemStateService.class);
        userService = mock(UserService.class);
        events = new ArrayList<>();
        service = new SignupService(stateService, userService, events::add);
    }

    @Test
    void startReturnsTicketAndKeepsPendingData() {
        when(stateService.beginSignup("Mario Rossi")).thenReturn(SIGNUP);

        SignupTicket ticket = service.start("Mario", "Rossi");

        assertThat(ticket).isEqualTo(new SignupTicket(REQUEST_ID, NOW.plusSeconds(30)));
        assertThat(service.pendingCount()).isEqualTo(1);
    }

    @Test
    void startWhileBusyPropagatesAndKeepsNothing() {
        when(stateService.beginSignup("Mario Rossi")).thenThrow(new SystemBusyException("misura in corso"));

        assertThatThrownBy(() -> service.start("Mario", "Rossi")).isInstanceOf(SystemBusyException.class);
        assertThat(service.pendingCount()).isZero();
    }

    @Test
    void scanRegistersUserWithNormalizedUid() {
        startSignup();
        when(userService.register("Mario", "Rossi", "04A1B2C3")).thenReturn(MARIO);

        service.onCardScanned(new NfcSignupMessage("04:a1:b2:c3", REQUEST_ID));

        verify(stateService).complete(REQUEST_ID);
        assertThat(events).containsExactly(new SignupCompletedEvent(REQUEST_ID, MARIO, "04A1B2C3"));
        assertThat(service.pendingCount()).isZero();
    }

    @Test
    void alreadyRegisteredCardFailsTheSignup() {
        startSignup();
        when(userService.register(anyString(), anyString(), anyString())).thenThrow(new CardAlreadyRegisteredException());

        service.onCardScanned(new NfcSignupMessage("04A1B2C3", REQUEST_ID));

        verify(stateService).complete(REQUEST_ID);
        assertThat(events).containsExactly(
                new SignupFailedEvent(REQUEST_ID, SignupFailedEvent.Reason.ALREADY_REGISTERED));
    }

    @Test
    void unexpectedErrorStillGivesTheClientAnOutcome() {
        startSignup();
        var dbDown = new DataAccessResourceFailureException("DB giù");
        when(userService.register(anyString(), anyString(), anyString())).thenThrow(dbDown);

        assertThatThrownBy(() -> service.onCardScanned(new NfcSignupMessage("04A1B2C3", REQUEST_ID)))
                .isSameAs(dbDown);
        assertThat(events).containsExactly(
                new SignupFailedEvent(REQUEST_ID, SignupFailedEvent.Reason.INTERNAL_ERROR));
    }

    @Test
    void scanForAnotherRequestIsDiscarded() {
        startSignup();

        service.onCardScanned(new NfcSignupMessage("04A1B2C3", UUID.randomUUID()));

        verify(stateService, never()).complete(any());
        verifyNoInteractions(userService);
        assertThat(events).isEmpty();
        assertThat(service.pendingCount()).isEqualTo(1);
    }

    @Test
    void scanWhileNotInSignupIsDiscarded() {
        when(stateService.current()).thenReturn(SystemState.idle());

        service.onCardScanned(new NfcSignupMessage("04A1B2C3", REQUEST_ID));

        verify(stateService, never()).complete(any());
        verifyNoInteractions(userService);
    }

    @Test
    void malformedUidKeepsTheSignupOpen() {
        startSignup();

        assertThatThrownBy(() -> service.onCardScanned(new NfcSignupMessage("nope", REQUEST_ID)))
                .isInstanceOf(InvalidDeviceMessageException.class);
        verify(stateService, never()).complete(any());
        assertThat(service.pendingCount()).isEqualTo(1);
    }

    @Test
    void scanRacingTheTimeoutIsDiscarded() {
        startSignup();
        doThrow(new StaleRequestException(REQUEST_ID)).when(stateService).complete(REQUEST_ID);

        service.onCardScanned(new NfcSignupMessage("04A1B2C3", REQUEST_ID));

        verifyNoInteractions(userService);
        assertThat(events).isEmpty();
    }

    @Test
    void cancelPublishesEventOnceAndIsIdempotent() {
        startSignup();
        when(stateService.cancel(REQUEST_ID)).thenReturn(true, false);

        service.cancel(REQUEST_ID);
        service.cancel(REQUEST_ID);

        verify(stateService, times(2)).cancel(REQUEST_ID);
        assertThat(service.pendingCount()).isZero();
        assertThat(events).containsExactly(new SignupCancelledEvent(REQUEST_ID));
    }

    @Test
    void cancelOfUnknownRequestDoesNothing() {
        service.cancel(UUID.randomUUID());

        assertThat(events).isEmpty();
    }

    @Test
    void expiryPublishesExpiredAndDropsPendingData() {
        startSignup();

        service.onStateChanged(new SystemStateChangedEvent(SIGNUP, SystemState.idle(), Reason.EXPIRED));

        assertThat(events).containsExactly(new SignupExpiredEvent(REQUEST_ID));
        assertThat(service.pendingCount()).isZero();
    }

    @Test
    void otherTransitionsAreIgnored() {
        SystemState measuring = SystemState.measuring(UUID.randomUUID(), 42, "Mario Rossi", NOW);
        service.onStateChanged(new SystemStateChangedEvent(measuring, SystemState.idle(), Reason.EXPIRED));
        service.onStateChanged(new SystemStateChangedEvent(SIGNUP, SystemState.idle(), Reason.CANCELLED));

        assertThat(events).isEmpty();
    }

    private void startSignup() {
        when(stateService.beginSignup("Mario Rossi")).thenReturn(SIGNUP);
        when(stateService.current()).thenReturn(SIGNUP);
        service.start("Mario", "Rossi");
    }
}
