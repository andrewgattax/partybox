package ch.usi.partyboxbe.event;

import java.util.UUID;

/** Signup annullato dal client (bottone Annulla, pagina chiusa) prima dello scan. */
public record SignupCancelledEvent(UUID requestId) {
}
