package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;

/** Aba "Exatidão geométrica" da RM (duas diagonais do quadrado, fatia 5). */
public class MrGeometryTabPanel implements MrResults.Listener {

    private static MrGeometryTabPanel instance;
    private JPanel box;

    public static JPanel create() {
        instance = new MrGeometryTabPanel();
        MrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JPanel section = UiKit.section("Exatidão geométrica (fatia 5)");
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
            box.add(MrUi.line("<b>" + head + "</b> &nbsp;<font color='#787E88'>(diâmetro do phantom; nominal "
                    + MrUi.num(AcrTolerances.MR_PHANTOM_DIAMETER_MM, 0) + " mm, tol. ±2%)</font>"));
            box.add(MrUi.line("&nbsp;&nbsp;Diâmetro 45° (sup-esq → inf-dir): " + MrUi.mm(r.geomDiag1Mm)
                    + MrUi.statusHtml(AcrTolerances.evalMrGeometry(r.geomDiag1Mm))));
            box.add(MrUi.line("&nbsp;&nbsp;Diâmetro 135° (inf-esq → sup-dir): " + MrUi.mm(r.geomDiag2Mm)
                    + MrUi.statusHtml(AcrTolerances.evalMrGeometry(r.geomDiag2Mm))));
            box.add(javax.swing.Box.createVerticalStrut(6));
        }
        box.revalidate(); box.repaint();
    }
}
