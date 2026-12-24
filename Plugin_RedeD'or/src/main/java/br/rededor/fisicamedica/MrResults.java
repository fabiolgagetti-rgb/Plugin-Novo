package br.rededor.fisicamedica;

import java.util.ArrayList;
import java.util.List;

import ij.ImagePlus;

/**
 * Hub de estado da análise de Ressonância Magnética, análogo ao {@link AcrResults}
 * da Tomografia. A aba principal de RM publica os resultados aqui e as abas de
 * detalhe (Espessura de corte, etc.) se atualizam.
 */
final class MrResults {

    private MrResults() {}

    interface Listener { void onMrResultsUpdated(); }

    private static final List<Listener> listeners = new ArrayList<>();
    private static SeriesData series;
    private static ImagePlus image;
    private static List<MrAcrAnalyser.MrResult> results = new ArrayList<>();

    static void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    static void publish(SeriesData sd, ImagePlus img, List<MrAcrAnalyser.MrResult> res) {
        series = sd;
        image = img;
        results = (res != null) ? res : new ArrayList<>();
        for (Listener l : new ArrayList<>(listeners)) {
            try { l.onMrResultsUpdated(); } catch (Exception ignore) {}
        }
    }

    static SeriesData series() { return series; }
    static ImagePlus image() { return image; }
    static List<MrAcrAnalyser.MrResult> results() { return results; }
}
