package ch.usi.partyboxbe.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.usi.partyboxbe.config.PartyboxProperties;
import ch.usi.partyboxbe.dto.api.DevicePresenceDto;
import ch.usi.partyboxbe.event.DevicePresenceChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent;
import ch.usi.partyboxbe.event.SystemStateChangedEvent.Reason;
import ch.usi.partyboxbe.exception.ReaderOfflineException;
import ch.usi.partyboxbe.exception.StaleRequestException;
import ch.usi.partyboxbe.exception.SystemBusyException;
import ch.usi.partyboxbe.model.Device;
import ch.usi.partyboxbe.model.Phase;
import ch.usi.partyboxbe.model.SystemState;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;

/**
 * Lo scheduler è finto: i task di timeout vengono catturati e il test li esegue quando vuole,
 * così le scadenze sono deterministiche.
 */
class SystemStateServiceTests {

    static final Instant NOW = Instant.parse("2026-12-03T20:00:00Z");

    TaskScheduler scheduler;
    List<ScheduledTask> scheduled;
    List<Object> events;
    SystemStateService service;

    record ScheduledTask(Runnable task, Instant at, ScheduledFuture<?> future) {}

    @BeforeEach
    void setUp() {
        scheduler = mock(TaskScheduler.class);
        scheduled = Collections.synchronizedList(new ArrayList<>());
        doAnswer(inv -> {
            ScheduledFuture<?> future = mock(ScheduledFuture.class);
            scheduled.add(new ScheduledTask(inv.getArgument(0), inv.getArgument(1), future));
            return future;
        }).when(scheduler).schedule(any(Runnable.class), any(Instant.class));

        events = Collections.synchronizedList(new ArrayList<>());
        service = new SystemStateService(props(), scheduler, Clock.fixed(NOW, ZoneOffset.UTC), events::add);
        // si parte da OFFLINE: i test partono con entrambi gli Arduino online, cioè da IDLE
        service.updatePresence(Device.NFC, true, null);
        service.updatePresence(Device.SENSOR, true, true);
        events.clear();
    }

    static PartyboxProperties props() {
        return new PartyboxProperties(
                new PartyboxProperties.Signup(Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(5)),
                new PartyboxProperties.Measurement(Duration.ofSeconds(15)),
                new PartyboxProperties.Cors(List.of("http://*:5173")));
    }

    @Test
    void startsIdleOnceBothDevicesAreOnline() {
        assertThat(service.current()).isEqualTo(SystemState.idle());
    }

    @Test
    void beginSignupMovesToSignupWithTimeout() {
        SystemState state = service.beginSignup("Mario Rossi");

        assertThat(state.phase()).isEqualTo(Phase.SIGNUP);
        assertThat(state.requestId()).isNotNull();
        assertThat(state.expiresAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(state.userName()).isEqualTo("Mario Rossi");
        assertThat(state.userId()).isNull();
        assertThat(service.current()).isEqualTo(state);
        assertThat(scheduled).singleElement().extracting(ScheduledTask::at).isEqualTo(NOW.plusSeconds(30));
        assertThat(lastEvent()).isEqualTo(new SystemStateChangedEvent(SystemState.idle(), state, Reason.STARTED));
    }

    @Test
    void beginMeasurementCarriesUserAndShorterTimeout() {
        SystemState state = service.beginMeasurement(42, "Mario Rossi");

        assertThat(state.phase()).isEqualTo(Phase.MEASURING);
        assertThat(state.userId()).isEqualTo(42L);
        assertThat(state.userName()).isEqualTo("Mario Rossi");
        assertThat(state.expiresAt()).isEqualTo(NOW.plusSeconds(15));
    }

    @Test
    void cannotBeginWhileBusy() {
        SystemState signup = service.beginSignup("Mario Rossi");

        assertThatThrownBy(() -> service.beginMeasurement(42, "Mario Rossi"))
                .isInstanceOf(SystemBusyException.class)
                .hasMessageContaining("registrazione");
        assertThatThrownBy(() -> service.beginSignup("Mario Rossi")).isInstanceOf(SystemBusyException.class);
        assertThat(service.current()).isEqualTo(signup);
        assertThat(events).hasSize(1);
        assertThat(scheduled).hasSize(1);
    }

    @Test
    void completeReturnsToIdleAndCancelsTimeout() {
        SystemState state = service.beginMeasurement(42, "Mario Rossi");

        service.complete(state.requestId());

        assertThat(service.current()).isEqualTo(SystemState.idle());
        verify(scheduled.getFirst().future()).cancel(false);
        assertThat(lastEvent()).isEqualTo(new SystemStateChangedEvent(state, SystemState.idle(), Reason.COMPLETED));
    }

    @Test
    void completeWithStaleRequestIdFails() {
        SystemState state = service.beginMeasurement(42, "Mario Rossi");

        assertThatThrownBy(() -> service.complete(UUID.randomUUID())).isInstanceOf(StaleRequestException.class);
        assertThat(service.current()).isEqualTo(state);

        service.complete(state.requestId());
        assertThatThrownBy(() -> service.complete(state.requestId())).isInstanceOf(StaleRequestException.class);
    }

    @Test
    void cancelIsIdempotent() {
        SystemState state = service.beginSignup("Mario Rossi");

        assertThat(service.cancel(state.requestId())).isTrue();
        assertThat(service.cancel(state.requestId())).isFalse();
        assertThat(service.cancel(UUID.randomUUID())).isFalse();

        assertThat(service.current()).isEqualTo(SystemState.idle());
        assertThat(events).extracting(e -> ((SystemStateChangedEvent) e).reason())
                .containsExactly(Reason.STARTED, Reason.CANCELLED);
    }

    @Test
    void timeoutExpiresTheOperation() {
        SystemState state = service.beginSignup("Mario Rossi");

        scheduled.getFirst().task().run();

        assertThat(service.current()).isEqualTo(SystemState.idle());
        SystemStateChangedEvent event = lastEvent();
        assertThat(event.reason()).isEqualTo(Reason.EXPIRED);
        assertThat(event.previous()).isEqualTo(state);
        assertThat(event.isExpiryOf(Phase.SIGNUP)).isTrue();
        assertThat(event.isExpiryOf(Phase.MEASURING)).isFalse();
    }

    @Test
    void timeoutAfterCompleteHasNoEffect() {
        SystemState first = service.beginMeasurement(42, "Mario Rossi");
        service.complete(first.requestId());
        SystemState second = service.beginSignup("Mario Rossi");
        int eventsBefore = events.size();

        // il timer della prima operazione scatta in ritardo (corsa timeout/complete)
        scheduled.getFirst().task().run();

        assertThat(service.current()).isEqualTo(second);
        assertThat(events).hasSize(eventsBefore);
    }

    @Test
    void sensorWarmupSwitchesBetweenIdleAndWarmup() {
        service.updatePresence(Device.SENSOR, true, false);
        assertThat(service.current()).isEqualTo(SystemState.warmup());
        assertThat(lastEvent()).isEqualTo(
                new SystemStateChangedEvent(SystemState.idle(), SystemState.warmup(), Reason.PRESENCE));

        service.updatePresence(Device.SENSOR, true, false); // nessun cambio, nessun evento
        assertThat(events).hasSize(1);

        service.updatePresence(Device.SENSOR, true, true);
        assertThat(service.current()).isEqualTo(SystemState.idle());
        assertThat(lastEvent()).isEqualTo(
                new SystemStateChangedEvent(SystemState.warmup(), SystemState.idle(), Reason.PRESENCE));
    }

    @Test
    void signupIsAllowedDuringWarmupAndReturnsToWarmup() {
        service.updatePresence(Device.SENSOR, true, false);

        SystemState signup = service.beginSignup("Mario Rossi");
        assertThat(lastEvent()).isEqualTo(new SystemStateChangedEvent(SystemState.warmup(), signup, Reason.STARTED));

        service.complete(signup.requestId());
        assertThat(service.current()).isEqualTo(SystemState.warmup());
    }

    @Test
    void measurementIsRefusedDuringWarmup() {
        service.updatePresence(Device.SENSOR, true, false);

        assertThatThrownBy(() -> service.beginMeasurement(42, "Mario Rossi"))
                .isInstanceOf(SystemBusyException.class)
                .hasMessageContaining("riscaldamento");
        assertThat(service.current()).isEqualTo(SystemState.warmup());
    }

    @Test
    void presenceChangeDuringOperationAppliesAtTheEnd() {
        SystemState signup = service.beginSignup("Mario Rossi");
        int eventsBefore = events.size();

        service.updatePresence(Device.SENSOR, true, false);
        assertThat(service.current()).isEqualTo(signup);
        assertThat(events).hasSize(eventsBefore);

        scheduled.getFirst().task().run(); // scade
        assertThat(service.current()).isEqualTo(SystemState.warmup());

        SystemState second = service.beginSignup("Luigi Verdi");
        service.updatePresence(Device.SENSOR, true, true); // il sensore finisce di scaldarsi durante la registrazione
        service.cancel(second.requestId());
        assertThat(service.current()).isEqualTo(SystemState.idle());

        // A2 cade durante una misura: la misura resta in corso, alla fine OFFLINE
        SystemState measuring = service.beginMeasurement(42, "Mario Rossi");
        service.updatePresence(Device.SENSOR, false, null);
        assertThat(service.current()).isEqualTo(measuring);
        scheduled.getLast().task().run(); // timeout della misura
        assertThat(service.current()).isEqualTo(SystemState.offline());
    }

    @Test
    void startsOfflineUntilBothDevicesAreOnline() {
        SystemStateService fresh = new SystemStateService(props(), scheduler, Clock.fixed(NOW, ZoneOffset.UTC), e -> {});
        assertThat(fresh.current()).isEqualTo(SystemState.offline());

        fresh.updatePresence(Device.NFC, true, null);
        assertThat(fresh.current()).isEqualTo(SystemState.offline());

        fresh.updatePresence(Device.SENSOR, true, true);
        assertThat(fresh.current()).isEqualTo(SystemState.idle());
    }

    @Test
    void offlineWinsOverWarmup() {
        service.updatePresence(Device.SENSOR, true, false);
        service.updatePresence(Device.NFC, false, null);
        assertThat(service.current()).isEqualTo(SystemState.offline());
        assertThat(lastEvent()).isEqualTo(
                new SystemStateChangedEvent(SystemState.warmup(), SystemState.offline(), Reason.PRESENCE));

        service.updatePresence(Device.NFC, true, null);
        assertThat(service.current()).isEqualTo(SystemState.warmup());
    }

    @Test
    void signupIsAllowedWithOnlyTheSensorOffline() {
        service.updatePresence(Device.SENSOR, false, null);
        assertThat(service.current()).isEqualTo(SystemState.offline());

        SystemState signup = service.beginSignup("Mario Rossi");
        assertThat(signup.phase()).isEqualTo(Phase.SIGNUP);
        assertThatThrownBy(() -> service.beginMeasurement(42, "Mario Rossi")).isInstanceOf(SystemBusyException.class);

        service.complete(signup.requestId());
        assertThat(service.current()).isEqualTo(SystemState.offline());
        assertThatThrownBy(() -> service.beginMeasurement(42, "Mario Rossi"))
                .isInstanceOf(SystemBusyException.class)
                .hasMessageContaining("offline");
    }

    @Test
    void signupIsRefusedWithTheReaderOffline() {
        service.updatePresence(Device.NFC, false, null);
        int eventsBefore = events.size();

        assertThatThrownBy(() -> service.beginSignup("Mario Rossi")).isInstanceOf(ReaderOfflineException.class);
        assertThat(service.current()).isEqualTo(SystemState.offline());
        assertThat(events).hasSize(eventsBefore);
        assertThat(scheduled).isEmpty();
    }

    @Test
    void presenceEventsDriveTheRestingPhase() {
        Instant since = NOW;
        service.onPresenceChanged(new DevicePresenceChangedEvent(Device.SENSOR, new DevicePresenceDto(true, false, since)));
        assertThat(service.current()).isEqualTo(SystemState.warmup());

        service.onPresenceChanged(new DevicePresenceChangedEvent(Device.NFC, new DevicePresenceDto(false, null, since)));
        assertThat(service.current()).isEqualTo(SystemState.offline());

        service.onPresenceChanged(new DevicePresenceChangedEvent(Device.NFC, new DevicePresenceDto(true, null, since)));
        service.onPresenceChanged(new DevicePresenceChangedEvent(Device.SENSOR, new DevicePresenceDto(false, null, since)));
        assertThat(service.current()).isEqualTo(SystemState.offline());

        service.onPresenceChanged(new DevicePresenceChangedEvent(Device.SENSOR, new DevicePresenceDto(true, true, since)));
        assertThat(service.current()).isEqualTo(SystemState.idle());
    }

    @Test
    void failingListenerDuringExpiryDoesNotEscapeTheTimerThread() {
        SystemStateService failing = new SystemStateService(
                new PartyboxProperties(
                        new PartyboxProperties.Signup(Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(5)),
                        new PartyboxProperties.Measurement(Duration.ofSeconds(15)),
                        new PartyboxProperties.Cors(List.of("x"))),
                scheduler, Clock.fixed(NOW, ZoneOffset.UTC),
                event -> {
                    if (((SystemStateChangedEvent) event).reason() == Reason.EXPIRED) {
                        throw new IllegalStateException("listener rotto");
                    }
                });
        failing.updatePresence(Device.NFC, true, null);
        failing.updatePresence(Device.SENSOR, true, true);
        failing.beginSignup("Mario Rossi");

        assertThatCode(() -> scheduled.getFirst().task().run()).doesNotThrowAnyException();
        assertThat(failing.current()).isEqualTo(SystemState.idle());
    }

    @Test
    void onlyOneConcurrentBeginWins() throws Exception {
        int threads = 32;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger won = new AtomicInteger();
        AtomicInteger busy = new AtomicInteger();
        try {
            for (int i = 0; i < threads; i++) {
                long userId = i;
                pool.submit(() -> {
                    start.await();
                    try {
                        service.beginMeasurement(userId, "Utente " + userId);
                        won.incrementAndGet();
                    } catch (SystemBusyException e) {
                        busy.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(won.get()).isEqualTo(1);
        assertThat(busy.get()).isEqualTo(threads - 1);
        assertThat(events).hasSize(1);
        assertThat(scheduled).hasSize(1);
    }

    private SystemStateChangedEvent lastEvent() {
        return (SystemStateChangedEvent) events.getLast();
    }
}
