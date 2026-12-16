package ch.usi.partyboxbe.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Valore imposto dalla dashboard per le misure di un utente (al massimo uno per utente): finché esiste,
 * ogni sua misura completata viene salvata con questo valore al posto di quello letto da A2.
 */
@Entity
@Table(name = "measurement_overrides")
@Getter
@Setter
@NoArgsConstructor
public class MeasurementOverride {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    /** Valore da salvare al posto di quello del sensore, in mV (0..3300), come {@code measurements.value_mv}. */
    @Column(name = "value_mv", nullable = false)
    private int valueMv;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public MeasurementOverride(User user, int valueMv) {
        this.user = user;
        this.valueMv = valueMv;
    }
}
