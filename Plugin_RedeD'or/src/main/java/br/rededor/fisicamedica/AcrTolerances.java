package br.rededor.fisicamedica;

import java.util.Locale;

/**
 * Tolerâncias de controle de qualidade para TC (ANVISA IN nº 93/2021) e valores
 * de referência do número de CT do phantom ACR (manual ACR CT QC 2017,
 * Módulo 1 - CT Number Accuracy).
 *
 * Alguns testes não têm limite obrigatório na IN 93 (ex.: CNR e ruído, que
 * dependem do protocolo); para esses, {@link Status#SEM_LIMITE} é usado.
 *
 * Fontes dos intervalos: ACR CT Quality Control Manual (2017). Content was
 * rephrased for compliance with licensing restrictions.
 */
final class AcrTolerances {

    private AcrTolerances() {}

    enum Status {
        CONFORME("Conforme"),
        NAO_CONFORME("Não conforme"),
        SEM_LIMITE("Sem limite (IN 93)"),
        INDISPONIVEL("N/A");

        final String label;
        Status(String label) { this.label = label; }
    }

    // ------------------------------------------------------------------
    // Valores de referência ACR 2017 (Módulo 1) e limites aceitáveis (HU)
    // ------------------------------------------------------------------

    /** Referência e intervalo aceitável do número de CT por material. */
    static final class CtRef {
        final String material;
        final double nominal;   // valor esperado (HU)
        final double min, max;  // intervalo aceitável (HU)
        CtRef(String material, double nominal, double min, double max) {
            this.material = material; this.nominal = nominal; this.min = min; this.max = max;
        }
    }

    // ACR CT Accreditation Phantom (Gammex 464), Módulo 1.
    static final CtRef WATER    = new CtRef("Água",        0.0,   -7.0,   7.0);
    static final CtRef BONE     = new CtRef("Osso",      925.0,  850.0, 970.0);
    static final CtRef ACRYLIC  = new CtRef("Acrílico",  120.0,  110.0, 135.0);
    static final CtRef POLY     = new CtRef("Polietileno", -95.0, -107.0, -84.0);
    static final CtRef AIR      = new CtRef("Ar",       -1000.0, -1005.0, -970.0);

    /** Uniformidade: diferença máxima centro-periferia aceitável (HU). */
    static final double UNIFORMITY_MAX_DIFF_HU = 5.0;

    /**
     * Número de CT (resultado geral IN 93): desvio do valor medido em relação ao
     * esperado. Água: ≤ 5 HU; ar fora do phantom: ≤ 10 HU.
     */
    static final double CT_WATER_MAX_DEV_HU = 5.0;
    static final double CT_AIR_OUT_MAX_DEV_HU = 10.0;

    static Status evalCtDeviation(double measuredHU, double expectedHU, double maxDevHU) {
        if (Double.isNaN(measuredHU)) return Status.INDISPONIVEL;
        return Math.abs(measuredHU - expectedHU) <= maxDevHU
                ? Status.CONFORME : Status.NAO_CONFORME;
    }

    /**
     * Espessura de corte (IN 93):
     *  - nominal &gt; 2 mm: desvio absoluto aceitável ≤ 1 mm;
     *  - nominal ≤ 2 mm: desvio relativo aceitável ≤ 50% da nominal.
     */
    static final double SLICE_THICKNESS_TOL_MM = 1.0;
    static final double SLICE_THICKNESS_THIN_MM = 2.0;   // limite "fino" (inclusive)
    static final double SLICE_THICKNESS_THIN_REL = 0.50;

    // ------------------------------------------------------------------
    // Avaliações
    // ------------------------------------------------------------------

    static Status evalCtNumber(CtRef ref, double measuredHU) {
        if (Double.isNaN(measuredHU)) return Status.INDISPONIVEL;
        return (measuredHU >= ref.min && measuredHU <= ref.max)
                ? Status.CONFORME : Status.NAO_CONFORME;
    }

    static Status evalUniformity(double maxDiffHU) {
        if (Double.isNaN(maxDiffHU)) return Status.INDISPONIVEL;
        return Math.abs(maxDiffHU) <= UNIFORMITY_MAX_DIFF_HU
                ? Status.CONFORME : Status.NAO_CONFORME;
    }

    static Status evalSliceThickness(double measuredMm, double nominalMm) {
        if (Double.isNaN(measuredMm) || Double.isNaN(nominalMm)) return Status.INDISPONIVEL;
        double tol = (nominalMm <= SLICE_THICKNESS_THIN_MM)
                ? nominalMm * SLICE_THICKNESS_THIN_REL
                : SLICE_THICKNESS_TOL_MM;
        return Math.abs(measuredMm - nominalMm) <= tol
                ? Status.CONFORME : Status.NAO_CONFORME;
    }

    /** Descrição textual da tolerância de espessura de corte para o nominal dado. */
    static String sliceThicknessToleranceText(double nominalMm) {
        if (Double.isNaN(nominalMm)) return "±1 mm";
        if (nominalMm <= SLICE_THICKNESS_THIN_MM) {
            return String.format(Locale.US, "±%.0f%% (%.2f mm)",
                    SLICE_THICKNESS_THIN_REL * 100, nominalMm * SLICE_THICKNESS_THIN_REL);
        }
        return "±1 mm";
    }

    // ==================================================================
    // Ressonância Magnética (phantom ACR)
    // ==================================================================

    /**
     * Diâmetro nominal do phantom ACR de RM (mm) — referência da exatidão
     * geométrica. O phantom grande do ACR tem diâmetro externo de ~190 mm (a
     * medição nos dados reais deu ~189.5 mm nas duas diagonais, confirmando).
     * Ajuste aqui se o seu phantom tiver outro diâmetro nominal.
     */
    static final double MR_PHANTOM_DIAMETER_MM = 190.0;

    /** Espessura de corte RM: desvio relativo aceitável (±15% do nominal). */
    static final double MR_SLICE_THICKNESS_REL = 0.15;
    /** Posição de corte RM: diferença das barras aceitável (≤ 2 mm, valor absoluto). */
    static final double MR_POSITION_MAX_MM = 2.0;
    /** Exatidão geométrica RM: desvio relativo do diâmetro aceitável (≤ 2%). */
    static final double MR_GEOMETRY_REL = 0.02;
    /** Ghosting RM (PSG): razão máxima aceitável (≤ 3%). */
    static final double MR_GHOSTING_MAX_PCT = 3.0;

    static Status evalMrSliceThickness(double measuredMm, double nominalMm) {
        if (Double.isNaN(measuredMm) || Double.isNaN(nominalMm) || nominalMm <= 0) return Status.INDISPONIVEL;
        return Math.abs(measuredMm - nominalMm) <= MR_SLICE_THICKNESS_REL * nominalMm
                ? Status.CONFORME : Status.NAO_CONFORME;
    }

    static Status evalMrPosition(double diffMm) {
        if (Double.isNaN(diffMm)) return Status.INDISPONIVEL;
        return Math.abs(diffMm) <= MR_POSITION_MAX_MM ? Status.CONFORME : Status.NAO_CONFORME;
    }

    static Status evalMrGeometry(double measuredMm) {
        if (Double.isNaN(measuredMm)) return Status.INDISPONIVEL;
        return Math.abs(measuredMm - MR_PHANTOM_DIAMETER_MM) <= MR_GEOMETRY_REL * MR_PHANTOM_DIAMETER_MM
                ? Status.CONFORME : Status.NAO_CONFORME;
    }

    static Status evalMrGhosting(double psgPct) {
        if (Double.isNaN(psgPct)) return Status.INDISPONIVEL;
        return psgPct <= MR_GHOSTING_MAX_PCT ? Status.CONFORME : Status.NAO_CONFORME;
    }
}
