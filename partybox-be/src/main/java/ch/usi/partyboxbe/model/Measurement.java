package ch.usi.partyboxbe.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

/** Singola misura di etanolo eseguita da A2 per un utente. */
@Entity
@Table(name = "measurements", indexes = @Index(name = "idx_measurements_user", columnList = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class Measurement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Valore massimo letto dal sensore durante la misura, in mV. */
    @Column(name = "value_mv", nullable = false)
    private int valueMv;

    /** Valore in aria pulita letto da A2 prima della misura (null se non inviato), per la taratura. */
    @Column(name = "baseline_mv")
    private Integer baselineMv;

    @CreationTimestamp
    @Column(name = "measured_at", nullable = false, updatable = false)
    private Instant measuredAt;

    public Measurement(User user, int valueMv) {
        this(user, valueMv, null);
    }

    public Measurement(User user, int valueMv, Integer baselineMv) {
        this.user = user;
        this.valueMv = valueMv;
        this.baselineMv = baselineMv;
    }
}
