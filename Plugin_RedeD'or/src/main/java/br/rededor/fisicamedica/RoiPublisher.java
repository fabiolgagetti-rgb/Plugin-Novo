package br.rededor.fisicamedica;

import java.awt.Color;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import ij.ImagePlus;
import ij.gui.Line;
import ij.gui.Roi;
import ij.plugin.frame.RoiManager;

/**
 * Publica no ROI Manager as ROIs usadas pelos testes de CQ, com nome, cor e
 * posicao de fatia. Nunca limpa ROIs do usuario (nao chama reset). Cada grupo
 * de teste pode ser republicado: as ROIs antigas daquele teste, da mesma
 * execucao, sao removidas antes de adicionar as novas.
 */
final class RoiPublisher {

    private RoiPublisher() {}

    static Color colorFor(String test) {
        if ("CT".equals(test)) return new Color(230, 125, 30);
        if ("Uniformidade".equals(test)) return new Color(35, 110, 210);
        if ("CNR".equals(test)) return new Color(35, 150, 75);
        if ("Espessura".equals(test)) return new Color(180, 65, 180);
        if ("Distancia".equals(test)) return new Color(235, 190, 30);
        if ("NPS".equals(test)) return new Color(20, 165, 175);
        if ("TTF".equals(test)) return new Color(205, 55, 55);
        return Color.YELLOW;
    }

    /** Publica um conjunto de ROIs; retorna quantas foram adicionadas. */
    static int publish(ImagePlus image, List<AcrQcAnalyser.RoiRecord> records) {
        if (image == null || records == null || records.isEmpty()) return 0;
        RoiManager manager = RoiManager.getInstance();
        if (manager == null) manager = new RoiManager();
        String runId = new SimpleDateFormat("HHmmss", Locale.US).format(new Date());
        int added = 0;
        for (AcrQcAnalyser.RoiRecord record : records) {
            if (record == null || record.roi == null || record.slice < 1) continue;
            Roi roi = (Roi) record.roi.clone();
            roi.setName(String.format(Locale.US, "ACR %s | %s | z=%03d",
                    runId, record.name, record.slice));
            roi.setStrokeColor(colorFor(record.test));
            roi.setStrokeWidth(record.roi instanceof Line ? 2.0 : 1.0);
            roi.setPosition(record.slice);
            roi.setImage(image);
            manager.add(image, roi, -1);
            added++;
        }
        manager.setVisible(true);
        manager.runCommand("Show All");
        return added;
    }

    /** Remove do ROI Manager as ROIs cujo nome contem o marcador de um teste. */
    static void removeByTestMarker(String testMarker) {
        RoiManager manager = RoiManager.getInstance();
        if (manager == null) return;
        Roi[] rois = manager.getRoisAsArray();
        if (rois == null) return;
        // Percorre de tras para frente para indices permanecerem validos.
        for (int i = rois.length - 1; i >= 0; i--) {
            String name = rois[i].getName();
            if (name != null && name.contains("| " + testMarker + " ")) {
                manager.select(i);
                manager.runCommand("Delete");
            }
        }
    }
}
