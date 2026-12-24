package br.rededor.fisicamedica;

import java.util.List;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.plugin.frame.RoiManager;

/**
 * Publica no ROI Manager as ROIs usadas pelos testes de CQ, do jeito usual do
 * ImageJ: cada ROI recebe um nome e e associada a sua fatia via setPosition,
 * sendo adicionada com addRoi (aparece apenas na fatia correspondente). Nao
 * forca cores e nunca limpa ROIs do usuario (nao chama reset).
 */
final class RoiPublisher {

    private RoiPublisher() {}

    /** Apaga todas as ROIs do ROI Manager (usado ao iniciar uma nova análise). */
    static void reset() {
        RoiManager manager = RoiManager.getInstance();
        if (manager != null) manager.reset();
    }

    /** Adiciona um conjunto de ROIs ao manager; retorna quantas foram adicionadas. */
    static int publish(ImagePlus image, List<AcrQcAnalyser.RoiRecord> records) {
        if (records == null || records.isEmpty()) return 0;
        RoiManager manager = RoiManager.getInstance();
        if (manager == null) manager = new RoiManager();
        int added = 0;
        for (AcrQcAnalyser.RoiRecord record : records) {
            if (record == null || record.roi == null || record.slice < 1) continue;
            Roi roi = (Roi) record.roi.clone();
            roi.setName(record.name + " (z=" + record.slice + ")");
            roi.setPosition(record.slice);
            manager.addRoi(roi);
            added++;
        }
        manager.runCommand("Show All");
        return added;
    }

    /** Publica ROIs de RM (MrRoi) no ROI Manager; retorna quantas foram adicionadas. */
    static int publishMr(List<MrAcrAnalyser.MrRoi> records) {
        if (records == null || records.isEmpty()) return 0;
        RoiManager manager = RoiManager.getInstance();
        if (manager == null) manager = new RoiManager();
        int added = 0;
        for (MrAcrAnalyser.MrRoi record : records) {
            if (record == null || record.roi == null || record.slice < 1) continue;
            Roi roi = (Roi) record.roi.clone();
            roi.setName(record.name + " (z=" + record.slice + ")");
            roi.setPosition(record.slice);
            manager.addRoi(roi);
            added++;
        }
        manager.runCommand("Show All");
        return added;
    }

    /** Remove do ROI Manager as ROIs cujo nome contem o marcador de um teste. */
    static void removeByTestMarker(String testMarker) {
        RoiManager manager = RoiManager.getInstance();
        if (manager == null) return;
        Roi[] rois = manager.getRoisAsArray();
        if (rois == null) return;
        for (int i = rois.length - 1; i >= 0; i--) {
            String name = rois[i].getName();
            if (name != null && name.startsWith(testMarker + " |")) {
                manager.select(i);
                manager.runCommand("Delete");
            }
        }
    }
}
