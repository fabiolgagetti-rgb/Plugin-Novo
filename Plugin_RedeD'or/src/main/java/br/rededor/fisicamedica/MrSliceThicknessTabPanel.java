package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;

/**
 * Aba "Espessura de corte" da Ressonância. Mostra, por conjunto (TE curto/longo
 * ou série única), a espessura de corte do ACR e as FWHM das rampas superior e
 * inferior, em texto no próprio painel.
 */
public class MrSliceThicknessTabPanel implements MrResults.Listener {

    private static MrSliceThicknessTabPanel instance;
    private JPanel box;

    public static JPanel create() {
        instance = new MrSliceThicknessTabPanel();
        MrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel section = UiKit.section("Espessura de corte (fatia 1)");
        box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UiKit.BG);
        box.add(MrUi.muted("Aguardando análise da série de RM."));
        section.add(box, BorderLayout.CENTER);
        root.add(section, BorderLayout.CENTER);
        return root;
    }

    @Override
    public void onMrResultsUpdated() {
        box.removeAll();
        List<MrAcrAnalyser.MrResult> res = MrResults.results();
        if (res == null || res.isEmpty()) {
            box.add(MrUi.muted("Análise não disponível."));
        } else {
            for (MrAcrAnalyser.MrResult r : res) {
                String head = r.label.isEmpty() ? "Série" : r.label;
                if (!r.found) { box.add(MrUi.line("<b>" + head + ":</b> " + r.message)); continue; }
                box.add(MrUi.line("<b>" + head + "</b>"));
                box.add(MrUi.line("&nbsp;&nbsp;FWHM rampa superior: " + MrUi.mm(r.fwhmSupMm)));
                box.add(MrUi.line("&nbsp;&nbsp;FWHM rampa inferior: " + MrUi.mm(r.fwhmInfMm)));
                AcrTolerances.Status st = AcrTolerances.evalMrSliceThickness(
                        r.sliceThicknessMm, r.sliceThicknessNominalMm);
                box.add(MrUi.line("&nbsp;&nbsp;<b>Espessura de corte: " + MrUi.mm(r.sliceThicknessMm) + "</b>"
                        + " (nominal " + MrUi.mm(r.sliceThicknessNominalMm) + ", tol. ±15%)"
                        + MrUi.statusHtml(st)));
                box.add(javax.swing.Box.createVerticalStrut(6));
            }
        }
        box.revalidate();
        box.repaint();
    }

}
