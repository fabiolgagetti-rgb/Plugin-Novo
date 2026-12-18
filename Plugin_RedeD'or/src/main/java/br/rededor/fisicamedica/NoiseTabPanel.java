package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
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

import ij.ImagePlus;

/**
 * Aba "Ruído (NPS)". Mostra a curva NPS, as fatias avaliadas, o número e o
 * tamanho das ROIs, o raio de distribuição, a variância total medida e a NPS
 * integrada. Pode reanalisar com parâmetros editáveis (detrending sempre
 * aplicado). Recebe o resultado da análise completa pela aba principal.
 */
public class NoiseTabPanel implements AcrResults.Listener {

    private static NoiseTabPanel instance;

    private JTextField roiSizeField, distRadiusField, numRoisField, slicesField;
    private UiKit.Card cardSlices, cardRois, cardRoiSize, cardDistRadius, cardVariance, cardIntegrated;
    private JLabel peakFreqValue, meanFreqValue, detrendValue, statusLabel;
    private XyChartPanel chart;
    private JButton reanalyzeBtn;

    public static JPanel create() {
        instance = new NoiseTabPanel();
        AcrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // Topo: parâmetros + cards de resumo
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBackground(UiKit.BG);
        top.add(buildParams());
        top.add(Box.createVerticalStrut(8));
        top.add(buildSummary());

        chart = new XyChartPanel("", "Frequência (ciclos/mm)", "NPS (HU²·mm²)");
        JPanel chartSection = UiKit.section("Curva NPS radial");
        chartSection.add(chart, BorderLayout.CENTER);

        root.add(top, BorderLayout.NORTH);
        root.add(chartSection, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildParams() {
        JPanel section = UiKit.section("Parâmetros do ruído (NPS)");
        UiKit.constrainHeight(section, 150);
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 5, 3, 5);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        roiSizeField = new JTextField("30", 5);
        distRadiusField = new JTextField("60", 5);
        numRoisField = new JTextField("12", 5);
        slicesField = new JTextField("", 14);

        int c = 0;
        addField(grid, g, 0, c++, "Tamanho ROI (mm):", roiSizeField);
        addField(grid, g, 0, c++, "Raio de distribuição (mm):", distRadiusField);
        c = 0;
        addField(grid, g, 1, c++, "Número de ROIs:", numRoisField);
        addField(grid, g, 1, c++, "Fatias (ex.: 14-19; vazio = auto):", slicesField);

        reanalyzeBtn = new JButton("Reanalisar ruído");
        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setBackground(UiKit.BG);
        actions.add(reanalyzeBtn);
        actions.add(statusLabel);
        g.gridx = 0; g.gridy = 2; g.gridwidth = 4;
        grid.add(actions, g);

        reanalyzeBtn.addActionListener(e -> reanalyze());
        section.add(grid, BorderLayout.CENTER);
        return section;
    }

    private JPanel buildSummary() {
        JPanel section = UiKit.section("Resultados");
        UiKit.constrainHeight(section, 190);
        cardSlices = new UiKit.Card("Fatias avaliadas");
        cardRois = new UiKit.Card("ROIs usadas");
        cardRoiSize = new UiKit.Card("Tamanho da ROI");
        cardDistRadius = new UiKit.Card("Raio de distribuição");
        cardVariance = new UiKit.Card("Variância total");
        cardIntegrated = new UiKit.Card("NPS integrada");
        JPanel cards = UiKit.cardGrid(2, 3, cardSlices, cardRois, cardRoiSize,
                cardDistRadius, cardVariance, cardIntegrated);

        peakFreqValue = UiKit.value();
        meanFreqValue = UiKit.value();
        detrendValue = UiKit.value();
        detrendValue.setText("Sempre aplicado (2ª ordem)");
        JPanel extra = new JPanel(new GridBagLayout());
        extra.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 6, 2, 16);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; g.gridy = 0; extra.add(UiKit.keyValue("Freq. de pico:", peakFreqValue), g);
        g.gridx = 1; extra.add(UiKit.keyValue("Freq. média:", meanFreqValue), g);
        g.gridx = 2; extra.add(UiKit.keyValue("Detrending:", detrendValue), g);

        JPanel wrap = new JPanel(new BorderLayout(0, 6));
        wrap.setBackground(UiKit.BG);
        wrap.add(cards, BorderLayout.CENTER);
        wrap.add(extra, BorderLayout.SOUTH);
        section.add(wrap, BorderLayout.CENTER);
        return section;
    }

    private static void addField(JPanel grid, GridBagConstraints g, int row, int col,
                                 String label, JTextField field) {
        g.gridy = row;
        g.gridx = col * 2; g.weightx = 0; grid.add(boldLabel(label), g);
        g.gridx = col * 2 + 1; g.weightx = 1; grid.add(field, g);
    }

    private static JLabel boldLabel(String s) {
        JLabel l = new JLabel(s);
        l.setFont(UiKit.LABEL_BOLD);
        l.setForeground(UiKit.TEXT);
        return l;
    }

    @Override
    public void onResultsUpdated() {
        AcrQcAnalyser.ImageQualityResult iq = AcrResults.iq();
        if (iq != null) {
            // Reflete nos campos os parâmetros efetivamente usados.
            roiSizeField.setText(trimNum(iq.npsRoiSizeMm));
            distRadiusField.setText(trimNum(iq.npsDistributionRadiusMm));
            numRoisField.setText(String.valueOf(iq.npsNumRois));
            slicesField.setText(formatSlices(iq.npsSliceList));
        }
        display(iq, "Resultado da análise do phantom.");
    }

    private void reanalyze() {
        final SeriesData sd = AcrResults.series() != null
                ? AcrResults.series() : ImageOpener.getActiveSeriesData();
        final ImagePlus image = AcrResults.image() != null
                ? AcrResults.image() : ImageOpener.getActiveImagePlus();
        if (sd == null || sd.getFiles().isEmpty()) {
            setStatus("Nenhuma série ativa.", UiKit.ERR);
            return;
        }
        final double roiSize, distRadius;
        final int numRois;
        final List<Integer> slices;
        try {
            roiSize = Double.parseDouble(roiSizeField.getText().trim().replace(',', '.'));
            distRadius = Double.parseDouble(distRadiusField.getText().trim().replace(',', '.'));
            numRois = Integer.parseInt(numRoisField.getText().trim());
            slices = parseSlices(slicesField.getText().trim());
        } catch (Exception ex) {
            setStatus("Parâmetros inválidos.", UiKit.ERR);
            return;
        }

        reanalyzeBtn.setEnabled(false);
        setStatus("Reanalisando ruído...", UiKit.ACCENT);
        new SwingWorker<AcrQcAnalyser.ImageQualityResult, Void>() {
            @Override
            protected AcrQcAnalyser.ImageQualityResult doInBackground() {
                return AcrQcAnalyser.reanalyzeNps(sd, slices, roiSize, distRadius, numRois);
            }

            @Override
            protected void done() {
                try {
                    AcrQcAnalyser.ImageQualityResult res = get();
                    if (res == null || !res.ok) {
                        setStatus("Falha: " + (res == null ? "sem resultado" : res.message), UiKit.ERR);
                        return;
                    }
                    // Mantém TTF/d' anteriores, troca somente os campos NPS.
                    mergeNpsInto(AcrResults.iq(), res);
                    display(AcrResults.iq(), "Reanálise concluída.");
                    NPSpanel.publishExternalResult(res.npsFreq, res.npsData, res.nps2D,
                            res.npsVariance, res.npsIntegrated, res.npsPeakFreq, res.npsMeanFreq);
                    RoiPublisher.removeByTestMarker("NPS");
                    RoiPublisher.publish(image, res.rois);
                    setStatus("Reanálise concluída. ROIs atualizadas.", UiKit.OK);
                } catch (Exception ex) {
                    setStatus("Erro: " + ex.getMessage(), UiKit.ERR);
                } finally {
                    reanalyzeBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    /** Copia os campos NPS de src para o resultado compartilhado dst. */
    private static void mergeNpsInto(AcrQcAnalyser.ImageQualityResult dst,
                                     AcrQcAnalyser.ImageQualityResult src) {
        if (dst == null) { AcrResults.updateImageQuality(src); return; }
        dst.npsFreq = src.npsFreq;
        dst.npsData = src.npsData;
        dst.nps2D = src.nps2D;
        dst.npsVariance = src.npsVariance;
        dst.npsIntegrated = src.npsIntegrated;
        dst.npsPeakFreq = src.npsPeakFreq;
        dst.npsMeanFreq = src.npsMeanFreq;
        dst.npsSlicesUsed = src.npsSlicesUsed;
        dst.npsRoisUsed = src.npsRoisUsed;
        dst.npsRoiSizeMm = src.npsRoiSizeMm;
        dst.npsDistributionRadiusMm = src.npsDistributionRadiusMm;
        dst.npsNumRois = src.npsNumRois;
        dst.npsSliceList = src.npsSliceList;
    }

    private void display(AcrQcAnalyser.ImageQualityResult iq, String okStatus) {
        if (iq == null || iq.npsData == null) {
            cardSlices.set("-"); cardRois.set("-"); cardRoiSize.set("-");
            cardDistRadius.set("-"); cardVariance.set("-"); cardIntegrated.set("-");
            peakFreqValue.setText("-"); meanFreqValue.setText("-");
            chart.clear();
            return;
        }
        cardSlices.set(String.valueOf(iq.npsSlicesUsed));
        cardRois.set(String.valueOf(iq.npsRoisUsed));
        cardRoiSize.set(UiKit.fmt(iq.npsRoiSizeMm, 0, "mm"));
        cardDistRadius.set(UiKit.fmt(iq.npsDistributionRadiusMm, 0, "mm"));
        cardVariance.set(UiKit.fmt(iq.npsVariance, 2, "HU²"));
        cardIntegrated.set(UiKit.fmt(iq.npsIntegrated, 2, null));
        peakFreqValue.setText(UiKit.fmt(iq.npsPeakFreq, 3, "cy/mm"));
        meanFreqValue.setText(UiKit.fmt(iq.npsMeanFreq, 3, "cy/mm"));

        List<XyChartPanel.Series> series = new ArrayList<>();
        series.add(new XyChartPanel.Series("NPS radial", iq.npsFreq, iq.npsData));
        chart.setSeries(series);
        setStatus(okStatus, UiKit.OK);
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private static String trimNum(double v) {
        if (Double.isNaN(v)) return "";
        if (v == Math.rint(v)) return String.valueOf((int) v);
        return String.valueOf(v);
    }

    private static String formatSlices(List<Integer> slices) {
        if (slices == null || slices.isEmpty()) return "";
        List<Integer> s = new ArrayList<>(slices);
        java.util.Collections.sort(s);
        return s.get(0) + "-" + s.get(s.size() - 1);
    }

    /** Aceita "14-19", "14,15,16" ou vazio (= auto). */
    private static List<Integer> parseSlices(String text) {
        if (text == null || text.isEmpty()) return null;
        List<Integer> out = new ArrayList<>();
        if (text.contains("-")) {
            String[] p = text.split("-");
            int a = Integer.parseInt(p[0].trim());
            int b = Integer.parseInt(p[1].trim());
            for (int z = Math.min(a, b); z <= Math.max(a, b); z++) out.add(z);
        } else {
            for (String tok : text.split("[,; ]+")) {
                if (!tok.trim().isEmpty()) out.add(Integer.parseInt(tok.trim()));
            }
        }
        return out;
    }
}
