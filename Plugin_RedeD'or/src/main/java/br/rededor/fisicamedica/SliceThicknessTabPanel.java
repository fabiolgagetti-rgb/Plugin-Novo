package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/**
 * Aba "Espessura de corte". Mostra os parâmetros (fatia analisada e espessura
 * nominal DICOM), o gráfico dos sinais (perfis das rampas) e o resultado medido
 * para as rampas superior e inferior. Reanalisável mudando a fatia analisada.
 */
public class SliceThicknessTabPanel implements AcrResults.Listener {

    private static SliceThicknessTabPanel instance;

    private JTextField sliceField;
    private JLabel statusLabel;
    private UiKit.Card cardSlice, cardDicom, cardTop, cardBottom;
    private XyChartPanel chart;
    private JButton reanalyzeBtn;

    public static JPanel create() {
        instance = new SliceThicknessTabPanel();
        AcrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBackground(UiKit.BG);
        top.add(buildParams());
        top.add(Box.createVerticalStrut(8));
        top.add(buildSummary());

        chart = new XyChartPanel("", "Posição (mm)", "HU");
        JPanel chartSection = UiKit.section("Sinais das rampas (perfis)");
        chartSection.add(chart, BorderLayout.CENTER);

        root.add(top, BorderLayout.NORTH);
        root.add(chartSection, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildParams() {
        JPanel section = UiKit.section("Parâmetros da espessura de corte");
        UiKit.constrainHeight(section, 110);
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 5, 3, 5);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        sliceField = new JTextField("", 6);
        g.gridx = 0; g.gridy = 0; grid.add(bold("Fatia analisada (vazio = centro do Módulo 1):"), g);
        g.gridx = 1; g.weightx = 1; grid.add(sliceField, g);

        reanalyzeBtn = new JButton("Reanalisar espessura");
        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setBackground(UiKit.BG);
        actions.add(reanalyzeBtn);
        actions.add(statusLabel);
        g.gridx = 0; g.gridy = 1; g.gridwidth = 2;
        grid.add(actions, g);

        reanalyzeBtn.addActionListener(e -> reanalyze());
        section.add(grid, BorderLayout.CENTER);
        return section;
    }

    private JPanel buildSummary() {
        JPanel section = UiKit.section("Resultados");
        UiKit.constrainHeight(section, 110);
        cardSlice = new UiKit.Card("Fatia analisada");
        cardDicom = new UiKit.Card("Espessura DICOM");
        cardTop = new UiKit.Card("Medida (superior)");
        cardBottom = new UiKit.Card("Medida (inferior)");
        section.add(UiKit.cardRow(cardSlice, cardDicom, cardTop, cardBottom), BorderLayout.CENTER);
        return section;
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
        if (qc != null && qc.mod1Center > 0) {
            sliceField.setText(String.valueOf(qc.mod1Center));
        }
        display(qc, "Resultado da análise do phantom.");
    }

    private void reanalyze() {
        final SeriesData sd = AcrResults.series() != null
                ? AcrResults.series() : ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) {
            setStatus("Nenhuma série ativa.", UiKit.ERR);
            return;
        }
        final int slice;
        try {
            String t = sliceField.getText().trim();
            slice = t.isEmpty() ? -1 : Integer.parseInt(t);
        } catch (Exception ex) {
            setStatus("Fatia inválida.", UiKit.ERR);
            return;
        }
        reanalyzeBtn.setEnabled(false);
        setStatus("Reanalisando espessura...", UiKit.ACCENT);
        new SwingWorker<AcrQcAnalyser.AcrQcResult, Void>() {
            @Override
            protected AcrQcAnalyser.AcrQcResult doInBackground() {
                return AcrQcAnalyser.reanalyzeSliceThickness(sd, slice);
            }
            @Override
            protected void done() {
                try {
                    AcrQcAnalyser.AcrQcResult res = get();
                    if (res == null || !res.found) {
                        setStatus("Falha: " + (res == null ? "sem resultado" : res.message), UiKit.ERR);
                        return;
                    }
                    // Atualiza os campos de espessura no resultado compartilhado.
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
                    display(res, "Reanálise concluída. ROIs atualizadas.");
                    RoiPublisher.removeByTestMarker("Espessura");
                    RoiPublisher.publish(
                            AcrResults.image() != null ? AcrResults.image() : ImageOpener.getActiveImagePlus(),
                            res.rois);
                } catch (Exception ex) {
                    setStatus("Erro: " + ex.getMessage(), UiKit.ERR);
                } finally {
                    reanalyzeBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    private void display(AcrQcAnalyser.AcrQcResult qc, String okStatus) {
        if (qc == null) {
            cardSlice.set("-"); cardDicom.set("-"); cardTop.set("-"); cardBottom.set("-");
            chart.clear();
            return;
        }
        cardSlice.set(qc.mod1Center > 0 ? String.valueOf(qc.mod1Center) : "-");
        cardDicom.set(UiKit.fmt(qc.sliceThicknessDicom, 2, "mm"));
        cardTop.set(UiKit.fmt(qc.sliceThicknessTop, 2, "mm"));
        cardBottom.set(UiKit.fmt(qc.sliceThicknessBottom, 2, "mm"));

        List<XyChartPanel.Series> series = new ArrayList<>();
        double step = Double.isNaN(qc.thkProfStepMm) ? 1.0 : qc.thkProfStepMm;
        addProfile(series, "Rampa sup. 1", qc.thkProfSup1, step);
        addProfile(series, "Rampa sup. 2", qc.thkProfSup2, step);
        addProfile(series, "Rampa inf. 1", qc.thkProfInf1, step);
        addProfile(series, "Rampa inf. 2", qc.thkProfInf2, step);
        if (series.isEmpty()) chart.clear(); else chart.setSeries(series);
        setStatus(okStatus, UiKit.OK);
    }

    private static void addProfile(List<XyChartPanel.Series> series, String name,
                                   double[] prof, double stepMm) {
        if (prof == null || prof.length == 0) return;
        double[] x = new double[prof.length];
        for (int i = 0; i < prof.length; i++) x[i] = i * stepMm;
        series.add(new XyChartPanel.Series(name, x, prof));
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }
}
