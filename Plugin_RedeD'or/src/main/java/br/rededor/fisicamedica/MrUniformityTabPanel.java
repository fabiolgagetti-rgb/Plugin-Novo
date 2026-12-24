package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;

/** Aba "Uniformidade e ghosting" da RM (PIU, SNR, PSG — fatia 7). */
public class MrUniformityTabPanel implements MrResults.Listener {

    private static MrUniformityTabPanel instance;
    private JPanel box;

    public static JPanel create() {
        instance = new MrUniformityTabPanel();
        MrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JPanel section = UiKit.section("Uniformidade (PIU), SNR e ghosting (PSG) — fatia 7");
        box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UiKit.BG);
        box.add(MrUi.muted("Aguardando análise da série de RM."));
        section.add(box, BorderLayout.CENTER);
        root.add(section, BorderLayout.CENTER);
        return root;
    }

    @Override public void onMrResultsUpdated() {
        box.removeAll();
        List<MrAcrAnalyser.MrResult> res = MrResults.results();
        if (res == null || res.isEmpty()) { box.add(MrUi.muted("Análise não disponível.")); }
        else for (MrAcrAnalyser.MrResult r : res) {
            String head = r.label.isEmpty() ? "Série" : r.label;
            if (!r.found) { box.add(MrUi.line("<b>" + head + ":</b> " + r.message)); continue; }
            if (r.numSlices < 7) { box.add(MrUi.line("<b>" + head + ":</b> fatia 7 ausente (nº de fatias < 7)")); continue; }
            box.add(MrUi.line("<b>" + head + "</b>"));
            box.add(MrUi.line("&nbsp;&nbsp;Sinal médio (ROI grande): " + MrUi.num(r.meanLarge, 1)
                    + " &nbsp;(SD " + MrUi.num(r.sdLarge, 2) + ")"));
            box.add(MrUi.line("&nbsp;&nbsp;SNR: " + MrUi.num(r.snr, 1)));
            box.add(MrUi.line("&nbsp;&nbsp;ROI máx: " + MrUi.num(r.maxRoiVal, 1)
                    + " &nbsp;|&nbsp; ROI mín: " + MrUi.num(r.minRoiVal, 1)));
            box.add(MrUi.line("&nbsp;&nbsp;<b>PIU: " + MrUi.pct(r.piu) + "</b>"));
            box.add(MrUi.line("&nbsp;&nbsp;Fundo (topo/base/esq/dir): "
                    + MrUi.num(r.bgTop,1) + " / " + MrUi.num(r.bgBot,1) + " / "
                    + MrUi.num(r.bgLeft,1) + " / " + MrUi.num(r.bgRight,1)));
            box.add(MrUi.line("&nbsp;&nbsp;<b>Ghosting (PSG): " + MrUi.pct(r.psg) + "</b>"
                    + " (tol. ≤ 3%)" + MrUi.statusHtml(AcrTolerances.evalMrGhosting(r.psg))));
            box.add(javax.swing.Box.createVerticalStrut(6));
        }
        box.revalidate(); box.repaint();
    }
}
