package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/**
 * Aba "Espessura de corte". Parâmetros no topo (fatia analisada), resultados em
 * texto simples e quatro gráficos separados das rampas (superior esq./dir. e
 * inferior esq./dir.). Reanalisável por fatia.
 */
public class SliceThicknessTabPanel implements AcrResults.Listener {

    private static SliceThicknessTabPanel instance;

    private JTextField sliceField;
    private JLabel statusLabel;
    private JLabel resultLabel;
    private XyChartPanel chartSup1, chartSup2, chartInf1, chartInf2;
    private JButton analyzeBtn;

    public static JPanel create() {
        instance = new SliceThicknessTabPanel();
        AcrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        root.add(buildTop(), BorderLayout.NORTH);
        root.add(buildCharts(), BorderLayout.CENTER);
        return root;
    }

    private JPanel buildTop() {
        JPanel top = new JPanel(new BorderLayout(6, 6));
        top.setBackground(UiKit.BG);

        JPanel params = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        params.setBackground(UiKit.BG);
        params.setBorder(BorderFactory.createTitledBorder("Parâmetros"));
        sliceField = new JTextField("", 6);
        analyzeBtn = new JButton("Analisar");
        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        params.add(bold("Fatia:"));
        params.add(sliceField);
        params.add(analyzeBtn);
        params.add(statusLabel);
        analyzeBtn.addActionListener(e -> analyze());

        resultLabel = new JLabel("Fatia: -   |   Nominal: -   |   Medida: -   |   Conformidade: -");
        resultLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        JPanel resultsWrap = new JPanel(new BorderLayout());
        resultsWrap.setBorder(BorderFactory.createTitledBorder("Resultados"));
        resultsWrap.setBackground(UiKit.BG);
        resultsWrap.add(resultLabel, BorderLayout.CENTER);

        top.add(params, BorderLayout.NORTH);
        top.add(resultsWrap, BorderLayout.CENTER);
        return top;
    }

    private JPanel buildCharts() {
        JPanel grid = new JPanel(new GridLayout(2, 2, 8, 8));
        grid.setBackground(UiKit.BG);
        chartSup1 = chart("Rampa superior esquerda");
        chartSup2 = chart("Rampa superior direita");
        chartInf1 = chart("Rampa inferior esquerda");
        chartInf2 = chart("Rampa inferior direita");
        grid.add(wrapChart("Superior esquerda", chartSup1));
        grid.add(wrapChart("Superior direita", chartSup2));
        grid.add(wrapChart("Inferior esquerda", chartInf1));
        grid.add(wrapChart("Inferior direita", chartInf2));
        return grid;
    }

    private XyChartPanel chart(String title) {
        XyChartPanel c = new XyChartPanel("", "Posição (mm)", "HU");
        c.setPreferredSize(new Dimension(380, 220));
        return c;
    }

    private JPanel wrapChart(String title, XyChartPanel chart) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.setBackground(UiKit.BG);
        p.add(chart, BorderLayout.CENTER);
        return p;
    }

    private static JLabel bold(String s) {
        JLabel l = new JLabel(s);
        l.setFont(UiKit.LABEL_BOLD);
        l.setForeground(UiKit.TEXT);
        return l;
    }

    @Override
    public void onResultsUpdated() {
        AcrQcAnalyser.AcrQcResult qc = AcrResults.qc();
        if (qc != null && qc.mod1Center > 0) sliceField.setText(String.valueOf(qc.mod1Center));
        display(qc, "Resultado da análise do phantom.");
    }

    private void analyze() {
        final SeriesData sd = AcrResults.series() != null
                ? AcrResults.series() : ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) { setStatus("Nenhuma série ativa.", UiKit.ERR); return; }
        final int slice;
        try {
            String t = sliceField.getText().trim();
            slice = t.isEmpty() ? -1 : Integer.parseInt(t);
        } catch (Exception ex) { setStatus("Fatia inválida.", UiKit.ERR); return; }

        analyzeBtn.setEnabled(false);
        setStatus("Analisando espessura...", UiKit.ACCENT);
        new SwingWorker<AcrQcAnalyser.AcrQcResult, Void>() {
            @Override protected AcrQcAnalyser.AcrQcResult doInBackground() {
                return AcrQcAnalyser.reanalyzeSliceThickness(sd, slice);
            }
            @Override protected void done() {
                try {
                    AcrQcAnalyser.AcrQcResult res = get();
                    if (res == null || !res.found) {
                        setStatus("Falha: " + (res == null ? "sem resultado" : res.message), UiKit.ERR);
                        return;
                    }
                    AcrQcAnalyser.AcrQcResult shared = AcrResults.qc();
                    if (shared != null) {
                        shared.sliceThicknessTop = res.sliceThicknessTop;
                        shared.sliceThicknessBottom = res.sliceThicknessBottom;
                        shared.sliceThicknessDicom = res.sliceThicknessDicom;
                        shared.thkProfSup1 = res.thkProfSup1;
                        shared.thkProfSup2 = res.thkProfSup2;
                        shared.thkProfInf1 = res.thkProfInf1;
                        shared.thkProfInf2 = res.thkProfInf2;
                        shared.thkProfStepMm = res.thkProfStepMm;
                        shared.mod1Center = res.mod1Center;
                    }
                    display(res, "Análise concluída. ROIs atualizadas.");
                    RoiPublisher.removeByTestMarker("Espessura");
                    RoiPublisher.publish(
                            AcrResults.image() != null ? AcrResults.image() : ImageOpener.getActiveImagePlus(),
                            res.rois);
                } catch (Exception ex) {
                    setStatus("Erro: " + ex.getMessage(), UiKit.ERR);
                } finally {
                    analyzeBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    private void display(AcrQcAnalyser.AcrQcResult qc, String okStatus) {
        if (qc == null) {
            resultLabel.setText("Fatia: -   |   Nominal: -   |   Medida: -   |   Conformidade: -");
            chartSup1.clear(); chartSup2.clear(); chartInf1.clear(); chartInf2.clear();
            return;
        }
        double measured = mean(qc.sliceThicknessTop, qc.sliceThicknessBottom);
        AcrTolerances.Status st = AcrTolerances.evalSliceThickness(measured, qc.sliceThicknessDicom);
        String tol = AcrTolerances.sliceThicknessToleranceText(qc.sliceThicknessDicom);
        resultLabel.setText(String.format(java.util.Locale.US,
                "<html>Fatia: %s &nbsp;|&nbsp; Nominal (DICOM): %s &nbsp;|&nbsp; "
                + "Medida sup.: %s &nbsp;|&nbsp; Medida inf.: %s &nbsp;|&nbsp; "
                + "Média: %s &nbsp;|&nbsp; Tolerância IN 93: %s &nbsp;|&nbsp; "
                + "<b>%s</b></html>",
                qc.mod1Center > 0 ? String.valueOf(qc.mod1Center) : "-",
                fmt(qc.sliceThicknessDicom, "mm"),
                fmt(qc.sliceThicknessTop, "mm"),
                fmt(qc.sliceThicknessBottom, "mm"),
                fmt(measured, "mm"),
                tol,
                st.label));
        resultLabel.setForeground(statusColor(st));

        double step = Double.isNaN(qc.thkProfStepMm) ? 1.0 : qc.thkProfStepMm;
        setChart(chartSup1, "Sup. esq.", qc.thkProfSup1, step);
        setChart(chartSup2, "Sup. dir.", qc.thkProfSup2, step);
        setChart(chartInf1, "Inf. esq.", qc.thkProfInf1, step);
        setChart(chartInf2, "Inf. dir.", qc.thkProfInf2, step);
        setStatus(okStatus, UiKit.OK);
    }

    private static void setChart(XyChartPanel chart, String name, double[] prof, double stepMm) {
        if (prof == null || prof.length == 0) { chart.clear(); return; }
        double[] x = new double[prof.length];
        for (int i = 0; i < prof.length; i++) x[i] = i * stepMm;
        List<XyChartPanel.Series> s = new ArrayList<>();
        s.add(new XyChartPanel.Series(name, x, prof));
        chart.setSeries(s);
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private static String fmt(double v, String unit) {
        if (Double.isNaN(v)) return "N/A";
        return String.format(java.util.Locale.US, "%.2f %s", v, unit).trim();
    }

    private static double mean(double a, double b) {
        boolean na = Double.isNaN(a), nb = Double.isNaN(b);
        if (na && nb) return Double.NaN;
        if (na) return b;
        if (nb) return a;
        return (a + b) / 2.0;
    }

    private static Color statusColor(AcrTolerances.Status st) {
        switch (st) {
            case CONFORME: return UiKit.OK;
            case NAO_CONFORME: return UiKit.ERR;
            default: return UiKit.MUTED;
        }
    }
}
