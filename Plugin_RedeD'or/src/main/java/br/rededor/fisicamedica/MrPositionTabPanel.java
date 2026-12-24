package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;

/** Aba "Posição de corte" da RM (diferença de comprimento das barras, fatias 1 e 11). */
public class MrPositionTabPanel implements MrResults.Listener {

    private static MrPositionTabPanel instance;
    private JPanel box;
    private XyChartPanel chartL, chartR;

    public static JPanel create() {
        instance = new MrPositionTabPanel();
        MrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JPanel section = UiKit.section("Exatidão da posição de corte (fatias 1 e 11)");
        box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UiKit.BG);
        box.add(MrUi.muted("Aguardando análise da série de RM."));
        section.add(box, BorderLayout.NORTH);

        JPanel charts = new JPanel(new GridLayout(1, 2, 8, 8));
        charts.setBackground(UiKit.BG);
        chartL = chart(); chartR = chart();
        charts.add(wrap("Perfil — barra esquerda (fatia 1)", chartL));
        charts.add(wrap("Perfil — barra direita (fatia 1)", chartR));
        section.add(charts, BorderLayout.CENTER);

        root.add(section, BorderLayout.CENTER);
        return root;
    }

    private static XyChartPanel chart() {
        XyChartPanel c = new XyChartPanel("", "Posição (mm)", "Sinal");
        c.setPreferredSize(new Dimension(380, 240));
        return c;
    }

    private static JPanel wrap(String title, XyChartPanel chart) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.setBackground(UiKit.BG);
        p.add(chart, BorderLayout.CENTER);
        return p;
    }

    @Override public void onMrResultsUpdated() {
        box.removeAll();
        List<MrAcrAnalyser.MrResult> res = MrResults.results();
        MrAcrAnalyser.MrResult chartSrc = null;
        if (res == null || res.isEmpty()) { box.add(MrUi.muted("Análise não disponível.")); }
        else for (MrAcrAnalyser.MrResult r : res) {
            String head = r.label.isEmpty() ? "Série" : r.label;
            if (!r.found) { box.add(MrUi.line("<b>" + head + ":</b> " + r.message)); continue; }
            if (chartSrc == null) chartSrc = r;
            box.add(MrUi.line("<b>" + head + "</b>"));
            box.add(MrUi.line("&nbsp;&nbsp;Fatia 1 — diferença das barras (Esq − Dir): " + MrUi.mm(r.posDiff1Mm)
                    + " (tol. ≤ 2 mm)" + MrUi.statusHtml(AcrTolerances.evalMrPosition(r.posDiff1Mm))));
            if (r.numSlices == 11) {
                box.add(MrUi.line("&nbsp;&nbsp;Fatia 11 — diferença das barras: " + MrUi.mm(r.posDiff11Mm)
                        + " (tol. ≤ 2 mm)" + MrUi.statusHtml(AcrTolerances.evalMrPosition(r.posDiff11Mm))));
            } else {
                box.add(MrUi.line("&nbsp;&nbsp;Fatia 11 — diferença das barras: N/A (nº de fatias ≠ 11)"));
            }
            box.add(javax.swing.Box.createVerticalStrut(6));
        }
        setChart(chartL, "Barra esquerda", chartSrc == null ? null : chartSrc.posProfLX,
                chartSrc == null ? null : chartSrc.posProfLY);
        setChart(chartR, "Barra direita", chartSrc == null ? null : chartSrc.posProfRX,
                chartSrc == null ? null : chartSrc.posProfRY);
        box.revalidate(); box.repaint();
    }

    private static void setChart(XyChartPanel chart, String name, double[] x, double[] y) {
        if (x == null || y == null || x.length == 0) { chart.clear(); return; }
        List<XyChartPanel.Series> s = new ArrayList<>();
        s.add(new XyChartPanel.Series(name, x, y));
        chart.setSeries(s);
    }
}
