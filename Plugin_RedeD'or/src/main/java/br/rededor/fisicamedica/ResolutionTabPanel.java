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
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;

/**
 * Aba "Resolução (TTF)". Mostra as curvas TTF de cada inserto detectado, os
 * parâmetros usados (fatias do Módulo 1) e a tabela com f50 e f10 por inserto.
 * Reanalisável mudando a seleção de fatias.
 */
public class ResolutionTabPanel implements AcrResults.Listener {

    private static ResolutionTabPanel instance;

    private JTextField slicesField;
    private JLabel statusLabel, slicesUsedValue;
    private DefaultTableModel tableModel;
    private XyChartPanel chart;
    private JButton reanalyzeBtn;

    public static JPanel create() {
        instance = new ResolutionTabPanel();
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
        top.add(buildTable());

        chart = new XyChartPanel("", "Frequência (ciclos/mm)", "TTF");
        JPanel chartSection = UiKit.section("Curvas TTF");
        chartSection.add(chart, BorderLayout.CENTER);

        root.add(top, BorderLayout.NORTH);
        root.add(chartSection, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildParams() {
        JPanel section = UiKit.section("Parâmetros da resolução (TTF)");
        UiKit.constrainHeight(section, 110);
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 5, 3, 5);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        slicesField = new JTextField("", 14);
        slicesUsedValue = UiKit.value();

        g.gridx = 0; g.gridy = 0; grid.add(bold("Fatias do Módulo 1 (ex.: 29-35; vazio = auto):"), g);
        g.gridx = 1; g.weightx = 1; grid.add(slicesField, g);
        g.gridx = 2; g.weightx = 0; grid.add(UiKit.keyValue("Fatias usadas:", slicesUsedValue), g);

        reanalyzeBtn = new JButton("Reanalisar TTF");
        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setBackground(UiKit.BG);
        actions.add(reanalyzeBtn);
        actions.add(statusLabel);
        g.gridx = 0; g.gridy = 1; g.gridwidth = 3;
        grid.add(actions, g);

        reanalyzeBtn.addActionListener(e -> reanalyze());
        section.add(grid, BorderLayout.CENTER);
        return section;
    }

    private JPanel buildTable() {
        JPanel section = UiKit.section("f50 e f10 por inserto");
        UiKit.constrainHeight(section, 160);
        tableModel = new DefaultTableModel(
                new String[]{"Inserto", "Contraste (HU)", "f50 (cy/mm)", "f10 (cy/mm)"}, 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable table = new JTable(tableModel);
        table.setRowHeight(21);
        table.getTableHeader().setReorderingAllowed(false);
        JScrollPane sp = new JScrollPane(table);
        section.add(sp, BorderLayout.CENTER);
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
        AcrQcAnalyser.ImageQualityResult iq = AcrResults.iq();
        if (iq != null && iq.ttfSliceList != null && !iq.ttfSliceList.isEmpty()) {
            slicesField.setText(formatSlices(iq.ttfSliceList));
        }
        display(iq, "Resultado da análise do phantom.");
    }

    private void reanalyze() {
        final SeriesData sd = AcrResults.series() != null
                ? AcrResults.series() : ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) {
            setStatus("Nenhuma série ativa.", UiKit.ERR);
            return;
        }
        final List<Integer> slices;
        try {
            slices = parseSlices(slicesField.getText().trim());
        } catch (Exception ex) {
            setStatus("Fatias inválidas.", UiKit.ERR);
            return;
        }
        reanalyzeBtn.setEnabled(false);
        setStatus("Reanalisando TTF...", UiKit.ACCENT);
        new SwingWorker<AcrQcAnalyser.ImageQualityResult, Void>() {
            @Override
            protected AcrQcAnalyser.ImageQualityResult doInBackground() {
                return AcrQcAnalyser.reanalyzeTtf(sd, slices);
            }
            @Override
            protected void done() {
                try {
                    AcrQcAnalyser.ImageQualityResult res = get();
                    if (res == null || !res.ok) {
                        setStatus("Falha: " + (res == null ? "sem resultado" : res.message), UiKit.ERR);
                        return;
                    }
                    mergeTtfInto(AcrResults.iq(), res);
                    display(AcrResults.iq(), "Reanálise concluída.");
                    TtfPanel.publishExternalResult(res.ttf, res.cal);
                    RoiPublisher.removeByTestMarker("TTF");
                    RoiPublisher.publish(
                            AcrResults.image() != null ? AcrResults.image() : ImageOpener.getActiveImagePlus(),
                            res.rois);
                    setStatus("Reanálise concluída. ROIs atualizadas.", UiKit.OK);
                } catch (Exception ex) {
                    setStatus("Erro: " + ex.getMessage(), UiKit.ERR);
                } finally {
                    reanalyzeBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    private static void mergeTtfInto(AcrQcAnalyser.ImageQualityResult dst,
                                     AcrQcAnalyser.ImageQualityResult src) {
        if (dst == null) { AcrResults.updateImageQuality(src); return; }
        dst.ttf = src.ttf;
        dst.lowestContrastInsertId = src.lowestContrastInsertId;
        dst.ttfFreqSel = src.ttfFreqSel;
        dst.ttfDataSel = src.ttfDataSel;
        dst.ttfF50.clear(); dst.ttfF50.putAll(src.ttfF50);
        dst.ttfF10.clear(); dst.ttfF10.putAll(src.ttfF10);
        dst.ttfSlicesUsed = src.ttfSlicesUsed;
        dst.ttfSliceList = src.ttfSliceList;
    }

    private void display(AcrQcAnalyser.ImageQualityResult iq, String okStatus) {
        tableModel.setRowCount(0);
        if (iq == null || iq.ttf == null || iq.ttf.ttfs == null || iq.ttf.ttfs.isEmpty()) {
            slicesUsedValue.setText("-");
            chart.clear();
            return;
        }
        slicesUsedValue.setText(iq.ttfSliceList == null ? "-" : formatSlices(iq.ttfSliceList));

        List<Integer> ids = new ArrayList<>(iq.ttf.ttfs.keySet());
        java.util.Collections.sort(ids);
        List<XyChartPanel.Series> series = new ArrayList<>();
        for (Integer id : ids) {
            double[] freq = iq.ttf.freqs.get(id);
            double[] data = iq.ttf.ttfs.get(id);
            if (freq == null || data == null) continue;
            Double contrast = iq.ttf.contrasts.get(id);
            Double f50 = iq.ttfF50.get(id);
            Double f10 = iq.ttfF10.get(id);
            String name = "Inserto " + (id + 1)
                    + (id == iq.lowestContrastInsertId ? " (alvo)" : "");
            series.add(new XyChartPanel.Series(name, freq, data));
            tableModel.addRow(new Object[]{
                    name,
                    contrast == null ? "-" : UiKit.fmt(contrast, 1, null),
                    f50 == null ? "-" : UiKit.fmt(f50, 3, null),
                    f10 == null ? "-" : UiKit.fmt(f10, 3, null)});
        }
        chart.setSeries(series);
        setStatus(okStatus, UiKit.OK);
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private static String formatSlices(List<Integer> slices) {
        if (slices == null || slices.isEmpty()) return "";
        List<Integer> s = new ArrayList<>(slices);
        java.util.Collections.sort(s);
        return s.get(0) + "-" + s.get(s.size() - 1);
    }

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
