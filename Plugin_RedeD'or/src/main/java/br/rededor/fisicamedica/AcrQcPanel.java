package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;

import ij.ImagePlus;

/**
 * Aba principal "CQ ACR". Contém apenas as informações da aquisição (DICOM), um
 * resumo geral simples dos resultados e a tabela de estruturas pronta para
 * copiar e colar no relatório (Excel). Os detalhes (ruído, resolução, espessura,
 * CNR/d') ficam em abas próprias, alimentadas pela mesma análise.
 */
public class AcrQcPanel {

    private static JLabel lblPatient, lblProtocol, lblKernel, lblThickness, lblKvp, lblMa,
            lblRotTime, lblPitch;
    private static JLabel statusLabel, roiCountLabel, geometryLabel;
    private static JLabel resThickness, resDistance, resNoise, resCnr, resDPrime, resAuc;
    private static javax.swing.JTextArea excelArea;
    private static JButton analyzeBtn, refreshBtn, copyBtn, showRoisBtn;
    private static String lastExcelLine = "";

    public static JPanel create() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        root.add(buildHeader(), BorderLayout.NORTH);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBackground(UiKit.BG);
        content.add(buildSummary());
        content.add(Box.createVerticalStrut(8));
        content.add(buildExcelSection());
        content.add(Box.createVerticalGlue());

        root.add(content, BorderLayout.CENTER);
        root.setPreferredSize(new Dimension(900, 650));

        refreshBtn.addActionListener(e -> refreshDicomInfo());
        analyzeBtn.addActionListener(e -> runAnalysis());
        copyBtn.addActionListener(e -> copyExcelLine());
        showRoisBtn.addActionListener(e -> showRoiManager());

        resetResults();
        refreshDicomInfo();
        return root;
    }

    // ------------------------------------------------------------------
    // Cabeçalho (DICOM + ações)
    // ------------------------------------------------------------------

    private static JPanel buildHeader() {
        JPanel wrapper = new JPanel(new BorderLayout(4, 6));
        wrapper.setBackground(UiKit.BG);

        JPanel header = UiKit.section("Informações da aquisição (DICOM)");
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 6, 3, 6);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        lblPatient = UiKit.value();
        lblProtocol = UiKit.value();
        lblKernel = UiKit.value();
        lblThickness = UiKit.value();
        lblKvp = UiKit.value();
        lblMa = UiKit.value();
        lblRotTime = UiKit.value();
        lblPitch = UiKit.value();

        int row = 0;
        row = headerRow(grid, g, row, "Paciente / série:", lblPatient, "Protocolo:", lblProtocol);
        row = headerRow(grid, g, row, "Kernel:", lblKernel, "Espessura:", lblThickness);
        row = headerRow(grid, g, row, "kVp:", lblKvp, "mA:", lblMa);
        headerRow(grid, g, row, "Tempo de rotação:", lblRotTime, "Pitch:", lblPitch);
        header.add(grid, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        actions.setBackground(UiKit.BG);
        refreshBtn = new JButton("Atualizar informações");
        analyzeBtn = new JButton("Analisar");
        analyzeBtn.setFont(analyzeBtn.getFont().deriveFont(java.awt.Font.BOLD));
        copyBtn = new JButton("Copiar linha Excel");
        showRoisBtn = new JButton("Mostrar ROI Manager");
        actions.add(refreshBtn);
        actions.add(analyzeBtn);
        actions.add(copyBtn);
        actions.add(showRoisBtn);

        statusLabel = UiKit.muted("Selecione uma série ACR e clique em Analisar.");
        roiCountLabel = new JLabel("ROIs: -", SwingConstants.RIGHT);
        roiCountLabel.setFont(UiKit.LABEL);
        roiCountLabel.setForeground(UiKit.MUTED);
        JPanel statusRow = new JPanel(new BorderLayout());
        statusRow.setBackground(UiKit.BG);
        statusRow.add(statusLabel, BorderLayout.CENTER);
        statusRow.add(roiCountLabel, BorderLayout.EAST);

        wrapper.add(header, BorderLayout.NORTH);
        wrapper.add(actions, BorderLayout.CENTER);
        wrapper.add(statusRow, BorderLayout.SOUTH);
        return wrapper;
    }

    private static int headerRow(JPanel p, GridBagConstraints g, int row,
                                 String k1, JLabel v1, String k2, JLabel v2) {
        g.gridwidth = 1;
        g.gridx = 0; g.gridy = row; g.weightx = 0; p.add(bold(k1), g);
        g.gridx = 1; g.weightx = 1; p.add(v1, g);
        g.gridx = 2; g.weightx = 0; p.add(bold(k2), g);
        g.gridx = 3; g.weightx = 1; p.add(v2, g);
        return row + 1;
    }

    // ------------------------------------------------------------------
    // Resumo geral
    // ------------------------------------------------------------------

    private static JPanel buildSummary() {
        JPanel section = UiKit.section("Resultados gerais (conformidade ANVISA IN nº 93/2021)");
        geometryLabel = UiKit.muted("Fatias analisadas: -");

        resThickness = resultLine();
        resDistance = resultLine();
        resNoise = resultLine();
        resCnr = resultLine();
        resDPrime = resultLine();
        resAuc = resultLine();

        JPanel lines = new JPanel();
        lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
        lines.setBackground(UiKit.BG);
        for (JLabel l : new JLabel[]{resThickness, resDistance, resNoise, resCnr, resDPrime, resAuc}) {
            l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
            lines.add(l);
            lines.add(Box.createVerticalStrut(3));
        }

        JPanel wrap = new JPanel(new BorderLayout(0, 6));
        wrap.setBackground(UiKit.BG);
        wrap.add(geometryLabel, BorderLayout.NORTH);
        wrap.add(lines, BorderLayout.CENTER);
        section.add(wrap, BorderLayout.CENTER);
        return section;
    }

    private static JLabel resultLine() {
        JLabel l = new JLabel("-");
        l.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 13));
        l.setForeground(UiKit.TEXT);
        return l;
    }

    // ------------------------------------------------------------------
    // Tabela de estruturas (para copiar ao Excel)
    // ------------------------------------------------------------------

    private static JPanel buildExcelSection() {
        JPanel section = UiKit.section("Linha para o relatório (copiar e colar no Excel)");
        excelArea = new javax.swing.JTextArea(4, 60);
        excelArea.setEditable(false);
        excelArea.setLineWrap(true);
        excelArea.setWrapStyleWord(false);
        excelArea.setFont(new java.awt.Font("Monospaced", java.awt.Font.PLAIN, 12));
        excelArea.setBackground(Color.WHITE);
        section.add(new JScrollPane(excelArea), BorderLayout.CENTER);
        return section;
    }

    private static JLabel bold(String s) {
        JLabel l = new JLabel(s);
        l.setFont(UiKit.LABEL_BOLD);
        l.setForeground(UiKit.TEXT);
        return l;
    }

    // ------------------------------------------------------------------
    // Infos DICOM
    // ------------------------------------------------------------------

    private static void refreshDicomInfo() {
        SeriesData sd = ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) {
            setInfo("(nenhuma série ativa)", "-", "-", "-", "-", "-", "-", "-");
            return;
        }
        File f = sd.getFiles().get(0);
        String meta = sd.getMetadata(f);
        String patient = orDash(tag(meta, "0010,0010"));
        String series = orDash(sd.getSeriesDescription());
        String protocol = tag(meta, "0018,1030");
        String kernel = tag(meta, "0018,1210");
        String thick = tag(meta, "0018,0050");
        String kvp = tag(meta, "0018,0060");
        String ma = tag(meta, "0018,1151");
        if (isBlank(ma)) ma = tag(meta, "0018,1152");
        String rot = tag(meta, "0018,9305");
        if (isBlank(rot)) rot = tag(meta, "0018,1150");
        String pitch = tag(meta, "0018,9311");

        setInfo(patient + " / " + series, orDash(protocol), orDash(kernel),
                isBlank(thick) ? "-" : thick + " mm",
                isBlank(kvp) ? "-" : kvp + " kV", orDash(ma),
                isBlank(rot) ? "-" : rot, orDash(pitch));
    }

    private static void setInfo(String patient, String protocol, String kernel, String thickness,
                                String kvp, String ma, String rot, String pitch) {
        lblPatient.setText(patient);
        lblProtocol.setText(protocol);
        lblKernel.setText(kernel);
        lblThickness.setText(thickness);
        lblKvp.setText(kvp);
        lblMa.setText(ma);
        lblRotTime.setText(rot);
        lblPitch.setText(pitch);
    }

    private static String tag(String meta, String t) { return DicomProcessor.getTag(meta, t); }
    private static boolean isBlank(String s) { return s == null || s.trim().isEmpty(); }
    private static String orDash(String s) { return isBlank(s) ? "-" : s.trim(); }

    // ------------------------------------------------------------------
    // Análise completa
    // ------------------------------------------------------------------

    private static void runAnalysis() {
        final SeriesData series = ImageOpener.getActiveSeriesData();
        final ImagePlus image = ImageOpener.getActiveImagePlus();
        if (series == null || series.getFiles().isEmpty()) {
            JOptionPane.showMessageDialog(null,
                    "Nenhuma série ativa. Abra o phantom ACR no navegador de arquivos.",
                    "CQ ACR", JOptionPane.WARNING_MESSAGE);
            return;
        }

        setBusy(true);
        status("Analisando módulos, testes de CQ, TTF, NPS e d′...", UiKit.ACCENT);
        final double[] eyeFilter = DetectabilityIndexPanel.getEyeFilterParams();

        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() {
                AcrQcAnalyser.AcrQcResult qc = AcrQcAnalyser.analyze(series);
                AcrQcAnalyser.ImageQualityResult iq = AcrQcAnalyser.runImageQualityPipeline(series, eyeFilter);
                return new Object[]{qc, iq};
            }

            @Override
            protected void done() {
                try {
                    Object[] out = get();
                    AcrQcAnalyser.AcrQcResult qc = (AcrQcAnalyser.AcrQcResult) out[0];
                    AcrQcAnalyser.ImageQualityResult iq = (AcrQcAnalyser.ImageQualityResult) out[1];

                    updateResults(qc, iq);
                    lastExcelLine = qc != null && qc.found ? qc.excelLine : "";
                    copyBtn.setEnabled(!lastExcelLine.isEmpty());

                    if (qc == null || !qc.found) {
                        roiCountLabel.setText("ROIs não publicadas");
                        status("Falha na análise de CQ: "
                                + (qc == null ? "resultado ausente" : qc.message), UiKit.ERR);
                        return;
                    }

                    boolean sameSeries = ImageOpener.getActiveSeriesData() == series;
                    boolean sameImage = image != null && ImageOpener.getActiveImagePlus() == image;
                    if (sameSeries && sameImage) {
                        // Publica no hub -> abas de detalhe se atualizam.
                        AcrResults.publish(series, image, qc, iq);
                        publishImageQuality(iq);
                        int roiCount = publishRois(image, qc, iq);
                        roiCountLabel.setText("ROIs publicadas: " + roiCount);
                        status("Análise concluída. Resultados distribuídos pelas abas.", UiKit.OK);
                    } else {
                        AcrResults.publish(series, image, qc, iq);
                        roiCountLabel.setText("ROIs não publicadas");
                        status("Análise concluída, mas a série ativa mudou; ROIs/curvas não publicadas.",
                                UiKit.WARN);
                    }
                } catch (Exception ex) {
                    status("Erro durante a análise: " + safeMessage(ex), UiKit.ERR);
                    ij.IJ.handleException(ex);
                } finally {
                    setBusy(false);
                }
            }
        }.execute();
    }

    private static int publishRois(ImagePlus image, AcrQcAnalyser.AcrQcResult qc,
                                   AcrQcAnalyser.ImageQualityResult iq) {
        java.util.List<AcrQcAnalyser.RoiRecord> records = new java.util.ArrayList<>();
        if (qc != null) records.addAll(qc.rois);
        if (iq != null) records.addAll(iq.rois);
        return RoiPublisher.publish(image, records);
    }

    private static void publishImageQuality(AcrQcAnalyser.ImageQualityResult iq) {
        if (iq == null || !iq.ok) return;
        if (iq.ttf != null && iq.ttf.ttfs != null && !iq.ttf.ttfs.isEmpty()) {
            TtfPanel.publishExternalResult(iq.ttf, iq.cal);
            // Pre-preenche as fatias usadas na aba TTF.
            if (iq.ttfSliceList != null && !iq.ttfSliceList.isEmpty()) {
                java.util.List<Integer> s = new java.util.ArrayList<>(iq.ttfSliceList);
                java.util.Collections.sort(s);
                TtfPanel.setSliceRange(s.get(0), s.get(s.size() - 1));
            }
        }
        if (iq.npsData != null && iq.npsFreq != null) {
            NPSpanel.publishExternalResult(iq.npsFreq, iq.npsData, iq.nps2D,
                    iq.npsVariance, iq.npsIntegrated, iq.npsPeakFreq, iq.npsMeanFreq);
            // Pre-preenche fatias, ROIs e raio (em px) na aba de Ruido.
            double px = (iq.cal != null && iq.cal.pixelWidth > 0) ? iq.cal.pixelWidth : 0.5;
            int roiSizePx = (int) Math.round(iq.npsRoiSizeMm / px);
            if (roiSizePx % 2 != 0) roiSizePx++;
            double distRadiusPx = iq.npsDistributionRadiusMm / px;
            NPSpanel.setParams(iq.npsSliceList, roiSizePx, iq.npsNumRois, distRadiusPx);
        }
        if (!Double.isNaN(iq.dPrime)) {
            DetectabilityIndexPanel.publishExternalResult(
                    iq.dPrime, iq.auc, iq.taskRadiusMm, iq.taskContrastHU,
                    iq.ttfFreqSel, iq.ttfDataSel, iq.npsFreq, iq.npsData, iq.nps2D);
        }
    }

    private static void updateResults(AcrQcAnalyser.AcrQcResult r,
                                      AcrQcAnalyser.ImageQualityResult iq) {
        resetResults();
        if (r == null || !r.found) return;

        geometryLabel.setText(String.format(Locale.US,
                "Phantom: fatias %d–%d   |   CT: %d   |   Uniformidade: %d   |   Baixo contraste: %d   |   Pinos: %d",
                r.phantomStart, r.phantomEnd, r.ctSlice, r.uniformitySlice,
                r.lowContrastSlice, r.pinSlice));

        // Espessura de corte: tolerância IN 93 vs. nominal (DICOM).
        double thk = mean(r.sliceThicknessTop, r.sliceThicknessBottom);
        AcrTolerances.Status stThk = AcrTolerances.evalSliceThickness(thk, r.sliceThicknessDicom);
        setLine(resThickness, "Espessura de corte",
                UiKit.fmt(thk, 2, "mm"),
                "nominal " + UiKit.fmt(r.sliceThicknessDicom, 2, "mm")
                        + ", tol. " + AcrTolerances.sliceThicknessToleranceText(r.sliceThicknessDicom),
                stThk);

        // Distância dos pinos: sem limite normativo específico na IN 93.
        setLine(resDistance, "Distância dos pinos",
                UiKit.fmt(r.pinDistance, 2, "mm"), "referência ~50 mm",
                AcrTolerances.Status.SEM_LIMITE);

        // Ruído central: sem limite único (depende do protocolo).
        setLine(resNoise, "Ruído central (SD)",
                UiKit.fmt(r.noise, 2, "HU"), "depende do protocolo",
                AcrTolerances.Status.SEM_LIMITE);

        // CNR: sem limite obrigatório na IN 93 (ACR recomenda > 1 para adulto).
        setLine(resCnr, "CNR",
                UiKit.fmt(r.cnr, 2, null), "sem limite (ref. ACR > 1)",
                AcrTolerances.Status.SEM_LIMITE);

        // d' e AUC: índices de desempenho, sem limite normativo na IN 93.
        setLine(resDPrime, "Índice de detectabilidade d'",
                iq != null ? UiKit.fmt(iq.dPrime, 3, null) : "-", "sem limite",
                AcrTolerances.Status.SEM_LIMITE);
        setLine(resAuc, "AUC",
                iq != null ? UiKit.fmt(iq.auc, 3, null) : "-", "sem limite",
                AcrTolerances.Status.SEM_LIMITE);

        if (excelArea != null) excelArea.setText(r.excelLine == null ? "" : r.excelLine);
    }

    /** Preenche uma linha "rótulo: valor | (tolerância) | status" com cor de conformidade. */
    private static void setLine(JLabel label, String name, String value, String tol,
                                AcrTolerances.Status st) {
        if (label == null) return;
        label.setText(String.format(
                "<html><b>%s:</b> %s &nbsp;<font color='#787E88'>(%s)</font> &nbsp;&ndash;&nbsp; <b>%s</b></html>",
                name, value, tol, st.label));
        label.setForeground(statusColor(st));
    }

    private static java.awt.Color statusColor(AcrTolerances.Status st) {
        switch (st) {
            case CONFORME: return UiKit.OK;
            case NAO_CONFORME: return UiKit.ERR;
            default: return UiKit.TEXT;
        }
    }

    private static double mean(double a, double b) {
        boolean na = Double.isNaN(a), nb = Double.isNaN(b);
        if (na && nb) return Double.NaN;
        if (na) return b;
        if (nb) return a;
        return (a + b) / 2.0;
    }

    private static void resetResults() {
        if (excelArea != null) excelArea.setText("");
        if (geometryLabel != null) geometryLabel.setText("Fatias analisadas: -");
        for (JLabel l : new JLabel[]{resThickness, resDistance, resNoise,
                resCnr, resDPrime, resAuc}) if (l != null) {
            l.setText("-"); l.setForeground(UiKit.MUTED);
        }
        lastExcelLine = "";
        if (copyBtn != null) copyBtn.setEnabled(false);
    }

    private static void setBusy(boolean busy) {
        analyzeBtn.setEnabled(!busy);
        refreshBtn.setEnabled(!busy);
    }

    private static void status(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private static void copyExcelLine() {
        if (lastExcelLine.isEmpty()) return;
        Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(lastExcelLine), null);
        status("Linha copiada para a área de transferência.", UiKit.OK);
    }

    private static void showRoiManager() {
        ij.plugin.frame.RoiManager m = ij.plugin.frame.RoiManager.getInstance();
        if (m == null) m = new ij.plugin.frame.RoiManager();
        m.setVisible(true);
    }

    private static String safeMessage(Exception ex) {
        Throwable cause = ex.getCause() == null ? ex : ex.getCause();
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
