package br.rededor.fisicamedica;

import java.util.ArrayList;
import java.util.List;

import ij.ImagePlus;

/**
 * Hub de estado compartilhado entre a aba principal "CQ ACR" e as abas de
 * detalhe (Ruido, Resolucao, Espessura, CNR/d'). A aba principal roda a analise
 * completa e publica o resultado aqui; as abas de detalhe se registram como
 * ouvintes e se atualizam. As abas de detalhe tambem podem reanalisar seu teste
 * e republicar o resultado parcial.
 *
 * Mantem o padrao estatico ja usado pelos paineis do plugin.
 */
final class AcrResults {

    private AcrResults() {}

    interface Listener {
        /** Chamado (na EDT) quando um novo resultado completo e publicado. */
        void onResultsUpdated();
    }

    private static final List<Listener> listeners = new ArrayList<>();

    private static SeriesData series;
    private static ImagePlus image;
    private static AcrQcAnalyser.AcrQcResult qc;
    private static AcrQcAnalyser.ImageQualityResult iq;

    static void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    /** Publica o resultado completo (apos "Analisar" na aba principal). */
    static void publish(SeriesData sd, ImagePlus img,
                        AcrQcAnalyser.AcrQcResult qcResult,
                        AcrQcAnalyser.ImageQualityResult iqResult) {
        series = sd;
        image = img;
        qc = qcResult;
        iq = iqResult;
        for (Listener l : new ArrayList<>(listeners)) {
            try { l.onResultsUpdated(); } catch (Exception ignore) {}
        }
    }

    static SeriesData series() { return series; }
    static ImagePlus image() { return image; }
    static AcrQcAnalyser.AcrQcResult qc() { return qc; }
    static AcrQcAnalyser.ImageQualityResult iq() { return iq; }

    /** Substitui apenas o resultado de qualidade de imagem (reanalise NPS/TTF). */
    static void updateImageQuality(AcrQcAnalyser.ImageQualityResult iqResult) {
        iq = iqResult;
    }
}
