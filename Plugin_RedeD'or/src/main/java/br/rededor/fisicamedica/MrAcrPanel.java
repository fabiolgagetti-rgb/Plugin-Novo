package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingWorker;

import ij.ImagePlus;

/**
 * Aba principal "CQ ACR RM". Carrega a série de RM ativa, roda a análise do
 * phantom ACR (separando TE curto/longo quando há 22 fatias) e publica os
 * resultados no hub {@link MrResults} para as abas de detalhe. Mostra um resumo
 * geral e republica as ROIs no ROI Manager.
 */
public class MrAcrPanel {

    private static JLabel statusLabel;
    private static JButton analyzeBtn;
    private static JPanel summaryBox;
    private static javax.swing.JTextArea excelArea;

    public static JPanel create() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        actions.setBackground(UiKit.BG);
        analyzeBtn = new JButton("Analisar");
        analyzeBtn.setFont(analyzeBtn.getFont().deriveFont(Font.BOLD));
        statusLabel = UiKit.muted("Selecione a série de RM do phantom ACR e clique em Analisar.");
        actions.add(analyzeBtn);
        actions.add(statusLabel);

        JPanel section = UiKit.section("Resultados gerais (RM)");
        summaryBox = new JPanel();
        summaryBox.setLayout(new BoxLayout(summaryBox, BoxLayout.Y_AXIS));
        summaryBox.setBackground(UiKit.BG);

        // Linha de resultados gerais (TSV) para colar em planilha, como na macro.
        excelArea = new javax.swing.JTextArea(4, 70);
        excelArea.setEditable(false);
        excelArea.setLineWrap(false);
        excelArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        excelArea.setBackground(Color.WHITE);

        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBackground(UiKit.BG);
        content.add(summaryBox, BorderLayout.NORTH);
        content.add(new javax.swing.JScrollPane(excelArea), BorderLayout.CENTER);
        section.add(content, BorderLayout.CENTER);

        root.add(actions, BorderLayout.NORTH);
        root.add(section, BorderLayout.CENTER);

        analyzeBtn.addActionListener(e -> runAnalysis());
        return root;
    }

    private static void runAnalysis() {
        final SeriesData sd = ImageOpener.getActiveSeriesData();
        final ImagePlus img = ImageOpener.getActiveImagePlus();
        if (sd == null || sd.getFiles().isEmpty()) {
            JOptionPane.showMessageDialog(null, "Nenhuma série ativa. Abra a série de RM do phantom ACR.",
                    "CQ ACR RM", JOptionPane.WARNING_MESSAGE);
            return;
        }
        analyzeBtn.setEnabled(false);
        status("Analisando o phantom ACR de RM...", UiKit.ACCENT);
        new SwingWorker<List<MrAcrAnalyser.MrResult>, Void>() {
            @Override protected List<MrAcrAnalyser.MrResult> doInBackground() {
                return MrAcrAnalyser.analyze(sd);
            }
            @Override protected void done() {
                try {
                    List<MrAcrAnalyser.MrResult> res = get();
                    renderSummary(res);
                    MrResults.publish(sd, img, res);
                    publishRois(res);
                    boolean anyOk = false;
                    for (MrAcrAnalyser.MrResult r : res) anyOk |= r.found;
                    status(anyOk ? "Análise concluída." : "Falha: "
                            + (res.isEmpty() ? "sem resultado" : res.get(0).message),
                            anyOk ? UiKit.OK : UiKit.ERR);
                } catch (Exception ex) {
                    status("Erro durante a análise: " + ex.getMessage(), UiKit.ERR);
                    ij.IJ.handleException(ex);
                } finally {
                    analyzeBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    private static void publishRois(List<MrAcrAnalyser.MrResult> res) {
        RoiPublisher.reset();   // reinicia o ROI Manager a cada nova análise
        java.util.List<MrAcrAnalyser.MrRoi> all = new java.util.ArrayList<>();
        for (MrAcrAnalyser.MrResult r : res) if (r.found) all.addAll(r.rois);
        RoiPublisher.publishMr(all);
    }

    private static void renderSummary(List<MrAcrAnalyser.MrResult> res) {
        summaryBox.removeAll();
        for (MrAcrAnalyser.MrResult r : res) {
            String head = r.label.isEmpty() ? "Série" : r.label;
            if (!r.found) {
                summaryBox.add(line("<b>" + head + ":</b> " + r.message, UiKit.ERR));
                continue;
            }
            summaryBox.add(line(String.format(java.util.Locale.US,
                    "<b>%s</b> (%d fatias, rotação %.2f°)", head, r.numSlices, r.rotationDeg), UiKit.TEXT));
            summaryBox.add(line(String.format(java.util.Locale.US,
                    "&nbsp;&nbsp;Espessura de corte: <b>%s</b> &nbsp;(FWHM sup %s, inf %s)",
                    fmt(r.sliceThicknessMm, "mm"), fmt(r.fwhmSupMm, "mm"), fmt(r.fwhmInfMm, "mm")), UiKit.TEXT));
            summaryBox.add(line(String.format(java.util.Locale.US,
                    "&nbsp;&nbsp;Posição de corte: F1 %s &nbsp;|&nbsp; F11 %s",
                    fmt(r.posDiff1Mm, "mm"), fmt(r.posDiff11Mm, "mm")), UiKit.TEXT));
            summaryBox.add(line(String.format(java.util.Locale.US,
                    "&nbsp;&nbsp;Geometria: diag1 %s &nbsp;|&nbsp; diag2 %s",
                    fmt(r.geomDiag1Mm, "mm"), fmt(r.geomDiag2Mm, "mm")), UiKit.TEXT));
            summaryBox.add(line(String.format(java.util.Locale.US,
                    "&nbsp;&nbsp;Uniformidade: PIU %s &nbsp;|&nbsp; SNR %s &nbsp;|&nbsp; Ghosting %s",
                    fmtPct(r.piu), fmt1(r.snr), fmtPct(r.psg)), UiKit.TEXT));
            summaryBox.add(javax.swing.Box.createVerticalStrut(6));
        }
        StringBuilder tsv = new StringBuilder(MrAcrAnalyser.excelHeader());
        for (MrAcrAnalyser.MrResult r : res) {
            if (r.found && r.excelLine != null && !r.excelLine.isEmpty())
                tsv.append('\n').append(r.excelLine);
        }
        excelArea.setText(tsv.toString());
        summaryBox.revalidate();
        summaryBox.repaint();
    }

    private static JLabel line(String html, Color color) {
        JLabel l = new JLabel("<html>" + html + "</html>");
        l.setFont(new Font("SansSerif", Font.PLAIN, 13));
        l.setForeground(color);
        l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return l;
    }

    private static String fmt(double v, String unit) {
        if (Double.isNaN(v)) return "N/A";
        return String.format(java.util.Locale.US, "%.3f %s", v, unit).trim();
    }

    private static String fmt1(double v) {
        return Double.isNaN(v) ? "N/A" : String.format(java.util.Locale.US, "%.1f", v);
    }

    private static String fmtPct(double v) {
        return Double.isNaN(v) ? "N/A" : String.format(java.util.Locale.US, "%.2f%%", v);
    }

    private static void status(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }
}
