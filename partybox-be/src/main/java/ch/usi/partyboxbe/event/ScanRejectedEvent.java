package ch.usi.partyboxbe.event;

import ch.usi.partyboxbe.model.Phase;

/** Scan su {@code nfc/scan} ignorato perché il sistema era già impegnato nella fase indicata. */
public record ScanRejectedEvent(Phase currentPhase) {
}
