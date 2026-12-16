package ch.usi.partyboxbe.model;

/**
 * Conversione del valore grezzo del sensore (mV) in mg/l di aria espirata e in una scala 0–100
 * (0 sobrio, 100 coma etilico). PROJECT_SPECS §6b.
 *
 * <p>La parte mV → mg/l è <b>inventata</b> e va tarata sul sensore reale; la scala 0–100 segue la
 * tabella delle specifiche, interpolata linearmente tra i punti.
 */
public final class AlcoholScale {

    /** Lettura del sensore con aria pulita. */
    static final int BASELINE_MV = 200;
    /** mV in più rispetto alla baseline per ogni mg/l. */
    static final double MV_PER_MG_L = 1500.0;

    /** Punti della tabella: mg/l di aria espirata → scala 0–100. */
    private static final double[][] POINTS = {
        {0.00, 0}, {0.10, 5}, {0.25, 12}, {0.40, 20}, {0.75, 35}, {1.25, 60}, {1.75, 85}, {2.00, 100},
    };

    private AlcoholScale() {
    }

    /** Valore convertito: mg/l (2 decimali) e percentuale intera 0–100. */
    public record Reading(double mgL, int percent) {
    }

    public static Reading fromMillivolts(int valueMv) {
        double mgL = mgPerLiter(valueMv);
        return new Reading(mgL, percent(mgL));
    }

    /** mV → mg/l di aria espirata, mai negativo, arrotondato a 2 decimali. */
    public static double mgPerLiter(int valueMv) {
        double raw = Math.max(0, (valueMv - BASELINE_MV) / MV_PER_MG_L);
        return Math.round(raw * 100) / 100.0;
    }

    /**
     * mg/l → mV, inverso di {@link #mgPerLiter} (per gli override impostati dalla dashboard): con 2 decimali
     * il valore torna identico.
     */
    public static int millivolts(double mgL) {
        return (int) Math.round(BASELINE_MV + Math.max(0, mgL) * MV_PER_MG_L);
    }

    /** mg/l → scala 0–100 per interpolazione lineare sulla tabella; 100 oltre i 2,00 mg/l. */
    public static int percent(double mgL) {
        if (mgL <= 0) {
            return 0;
        }
        for (int i = 1; i < POINTS.length; i++) {
            double[] lo = POINTS[i - 1];
            double[] hi = POINTS[i];
            if (mgL <= hi[0]) {
                double t = (mgL - lo[0]) / (hi[0] - lo[0]);
                return (int) Math.round(lo[1] + t * (hi[1] - lo[1]));
            }
        }
        return 100;
    }
}
