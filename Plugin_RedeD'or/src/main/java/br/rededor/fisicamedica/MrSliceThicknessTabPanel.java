package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JPanel;

/**
 * Aba "Espessura de corte" da Ressonância. Mostra, por conjunto (TE curto/longo
 * ou série única), a espessura de corte do ACR e as FWHM das rampas superior e
 * inferior (texto), além dos perfis das duas rampas em gráficos (como na aba de
 * espessura de corte de TC).
 */
public class MrSliceThicknessTabPanel implements MrResults.Listener {

    private static MrSliceThicknessTabPanel instance;
    private JPanel box;
    private XyChartPanel chartSup, chartInf;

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
        section.add(box, BorderLayout.NORTH);

        JPanel charts = new JPanel(new GridLayout(1, 2, 8, 8));
        charts.setBackground(UiKit.BG);
        chartSup = chart("Rampa superior");
        chartInf = chart("Rampa inferior");
        charts.add(wrap("Perfil — rampa superior", chartSup));
        charts.add(wrap("Perfil — rampa inferior", chartInf));
        section.add(charts, BorderLayout.CENTER);

        root.add(section, BorderLayout.CENTER);
        return root;
    }

    private static XyChartPanel chart(String name) {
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

    @Override
    public void onMrResultsUpdated() {
        box.removeAll();
        List<MrAcrAnalyser.MrResult> res = MrResults.results();
        MrAcrAnalyser.MrResult chartSrc = null;
        if (res == null || res.isEmpty()) {
            box.add(MrUi.muted("Análise não disponível."));
        } else {
            for (MrAcrAnalyser.MrResult r : res) {
                String head = r.label.isEmpty() ? "Série" : r.label;
                if (!r.found) { box.add(MrUi.line("<b>" + head + ":</b> " + r.message)); continue; }
                if (chartSrc == null) chartSrc = r;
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
        setChart(chartSup, "Rampa superior", chartSrc == null ? null : chartSrc.thkProfSupX,
                chartSrc == null ? null : chartSrc.thkProfSupY);
        setChart(chartInf, "Rampa inferior", chartSrc == null ? null : chartSrc.thkProfInfX,
                chartSrc == null ? null : chartSrc.thkProfInfY);
        box.revalidate();
        box.repaint();
    }

    private static void setChart(XyChartPanel chart, String name, double[] x, double[] y) {
        if (x == null || y == null || x.length == 0) { chart.clear(); return; }
        List<XyChartPanel.Series> s = new ArrayList<>();
        s.add(new XyChartPanel.Series(name, x, y));
        chart.setSeries(s);
    }
}
