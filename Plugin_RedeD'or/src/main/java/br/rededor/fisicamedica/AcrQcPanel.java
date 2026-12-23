package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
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
            lblRotTime, lblPitch, lblCtdi, lblDlp;
    private static JLabel statusLabel, geometryLabel;
    private static JLabel resCtWater, resCtAirOut, resUniformity, resThickness,
            resDistance, resNoise, resCnr, resDPrime, resAuc;
    private static javax.swing.JTextArea excelArea;
    private static JButton analyzeBtn, refreshBtn;

    public static JPanel create() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        root.add(buildHeader(), BorderLayout.NORTH);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBackground(UiKit.BG);
        content.add(buildSummary());
        content.add(Box.createVerticalGlue());

        root.add(content, BorderLayout.CENTER);
        root.setPreferredSize(new Dimension(900, 650));

        refreshBtn.addActionListener(e -> refreshDicomInfo());
        analyzeBtn.addActionListener(e -> runAnalysis());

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
        lblCtdi = UiKit.value();
        lblDlp = UiKit.value();

        int row = 0;
        row = headerRow(grid, g, row, "Paciente / série:", lblPatient, "Protocolo:", lblProtocol);
        row = headerRow(grid, g, row, "Kernel:", lblKernel, "Espessura:", lblThickness);
        row = headerRow(grid, g, row, "kVp:", lblKvp, "mA:", lblMa);
        row = headerRow(grid, g, row, "Tempo de rotação:", lblRotTime, "Pitch:", lblPitch);
        headerRow(grid, g, row, "CTDIvol:", lblCtdi, "DLP:", lblDlp);
        header.add(grid, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        actions.setBackground(UiKit.BG);
        refreshBtn = new JButton("Atualizar informações");
        analyzeBtn = new JButton("Analisar");
        analyzeBtn.setFont(analyzeBtn.getFont().deriveFont(java.awt.Font.BOLD));
        actions.add(refreshBtn);
        actions.add(analyzeBtn);

        statusLabel = UiKit.muted("Selecione uma série ACR e clique em Analisar.");
        JPanel statusRow = new JPanel(new BorderLayout());
        statusRow.setBackground(UiKit.BG);
        statusRow.add(statusLabel, BorderLayout.CENTER);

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
        JPanel section = UiKit.section("Resultados gerais");
        geometryLabel = UiKit.muted("Fatias analisadas: -");

        resCtWater = resultLine();
        resCtAirOut = resultLine();
        resUniformity = resultLine();
        resThickness = resultLine();
        resDistance = resultLine();
        resNoise = resultLine();
        resCnr = resultLine();
        resDPrime = resultLine();
        resAuc = resultLine();

        JPanel lines = new JPanel();
        lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
        lines.setBackground(UiKit.BG);
        for (JLabel l : new JLabel[]{resCtWater, resCtAirOut, resUniformity, resThickness,
                resDistance, resNoise, resCnr, resDPrime, resAuc}) {
            l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
            lines.add(l);
            lines.add(Box.createVerticalStrut(3));
        }

        // Linha para o relatório (Excel) agrupada junto dos resultados, sem texto prévio.
        excelArea = new javax.swing.JTextArea(2, 60);
        excelArea.setEditable(false);
        excelArea.setLineWrap(true);
        excelArea.setWrapStyleWord(false);
        excelArea.setFont(new java.awt.Font("Monospaced", java.awt.Font.PLAIN, 12));
        excelArea.setBackground(Color.WHITE);

        JPanel wrap = new JPanel(new BorderLayout(0, 6));
        wrap.setBackground(UiKit.BG);
        wrap.add(geometryLabel, BorderLayout.NORTH);
        wrap.add(lines, BorderLayout.CENTER);
        wrap.add(new JScrollPane(excelArea), BorderLayout.SOUTH);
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
            setInfo("(nenhuma série ativa)", "-", "-", "-", "-", "-", "-", "-", "-", "-");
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

        // CTDIvol/DLP: da própria imagem ou, se ausentes, do Relatório de Dose
        // do estudo (casado pelo evento de exposição).
        String ctdi = null, dlp = null;
        String doseSuffix = "";
        DoseReport.DoseValues dv = DoseReport.resolve(sd);
        if (dv != null) {
            ctdi = dv.ctdiVol;
            dlp = dv.dlp;
            if (dv.fromReport) {
                doseSuffix = dv.ambiguous
                        ? " (relatório de dose — verificar evento)"
                        : " (relatório de dose)";
            }
        }

        setInfo(patient + " / " + series, orDash(protocol), orDash(kernel),
                isBlank(thick) ? "-" : thick + " mm",
                isBlank(kvp) ? "-" : kvp + " kV", orDash(ma),
                isBlank(rot) ? "-" : rot, orDash(pitch),
                isBlank(ctdi) ? "-" : ctdi + " mGy" + doseSuffix,
                isBlank(dlp) ? "-" : dlp + " mGy·cm" + doseSuffix);
    }

    private static void setInfo(String patient, String protocol, String kernel, String thickness,
                                String kvp, String ma, String rot, String pitch,
                                String ctdi, String dlp) {
        lblPatient.setText(patient);
        lblProtocol.setText(protocol);
        lblKernel.setText(kernel);
        lblThickness.setText(thickness);
        lblKvp.setText(kvp);
        lblMa.setText(ma);
        lblRotTime.setText(rot);
        lblPitch.setText(pitch);
        lblCtdi.setText(ctdi);
        lblDlp.setText(dlp);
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

                    if (qc == null || !qc.found) {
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
                        publishRois(image, qc, iq);
                        status("Análise concluída.", UiKit.OK);
                    } else {
                        AcrResults.publish(series, image, qc, iq);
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
        // Reinicia o ROI Manager a cada nova análise para as ROIs não se misturarem.
        RoiPublisher.reset();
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

        // Número de CT - água (desvio ≤ 5 HU, IN 93).
        double water = (r.water != null && r.water.valid) ? r.water.mean : Double.NaN;
        AcrTolerances.Status stWater = AcrTolerances.evalCtDeviation(
                water, AcrTolerances.WATER.nominal, AcrTolerances.CT_WATER_MAX_DEV_HU);
        setLine(resCtWater, "Número de CT - água", UiKit.fmt(water, 2, "HU"),
                "desvio ≤ 5 HU", stWater);

        // Número de CT - ar externo (desvio ≤ 10 HU, IN 93).
        double airOut = (r.airOut != null && r.airOut.valid) ? r.airOut.mean : Double.NaN;
        AcrTolerances.Status stAir = AcrTolerances.evalCtDeviation(
                airOut, AcrTolerances.AIR.nominal, AcrTolerances.CT_AIR_OUT_MAX_DEV_HU);
        setLine(resCtAirOut, "Número de CT - ar externo", UiKit.fmt(airOut, 2, "HU"),
                "desvio ≤ 10 HU", stAir);

        // Uniformidade (diferença centro-periferia ≤ 5 HU, IN 93).
        AcrTolerances.Status stUni = AcrTolerances.evalUniformity(r.maxUniformityDiff);
        setLine(resUniformity, "Uniformidade (dif. centro-periferia)",
                UiKit.fmt(r.maxUniformityDiff, 2, "HU"), "≤ 5 HU", stUni);

        // Espessura de corte: tolerância IN 93 vs. nominal (DICOM).
        double thk = mean(r.sliceThicknessTop, r.sliceThicknessBottom);
        AcrTolerances.Status stThk = AcrTolerances.evalSliceThickness(thk, r.sliceThicknessDicom);
        setLine(resThickness, "Espessura de corte", UiKit.fmt(thk, 2, "mm"),
                "nominal " + UiKit.fmt(r.sliceThicknessDicom, 2, "mm")
                        + ", tol. " + AcrTolerances.sliceThicknessToleranceText(r.sliceThicknessDicom),
                stThk);

        // Distância dos pinos, ruído, CNR, d' e AUC: sem limite normativo na IN 93.
        setLine(resDistance, "Distância dos pinos",
                UiKit.fmt(r.pinDistance, 2, "mm"), null, AcrTolerances.Status.SEM_LIMITE);
        setLine(resNoise, "Ruído central (SD)",
                UiKit.fmt(r.noise, 2, "HU"), null, AcrTolerances.Status.SEM_LIMITE);
        setLine(resCnr, "CNR",
                UiKit.fmt(r.cnr, 2, null), null, AcrTolerances.Status.SEM_LIMITE);
        setLine(resDPrime, "Índice de detectabilidade d'",
                iq != null ? UiKit.fmt(iq.dPrime, 3, null) : "-", null, AcrTolerances.Status.SEM_LIMITE);
        setLine(resAuc, "AUC",
                iq != null ? UiKit.fmt(iq.auc, 3, null) : "-", null, AcrTolerances.Status.SEM_LIMITE);

        if (excelArea != null) excelArea.setText(r.excelLine == null ? "" : r.excelLine);
    }

    /**
     * Preenche uma linha "rótulo: valor [tolerância] [status]". Quando não há
     * tolerância normativa (tol == null e status SEM_LIMITE) não escreve nenhum
     * comentário: mostra apenas rótulo e valor.
     */
    private static void setLine(JLabel label, String name, String value, String tol,
                                AcrTolerances.Status st) {
        if (label == null) return;
        boolean noLimit = (st == AcrTolerances.Status.SEM_LIMITE);
        String html;
        if (noLimit) {
            String tolPart = (tol == null || tol.isEmpty())
                    ? "" : " &nbsp;<font color='#787E88'>(" + tol + ")</font>";
            html = String.format("<html><b>%s:</b> %s%s</html>", name, value, tolPart);
            label.setForeground(UiKit.TEXT);
        } else {
            String tolPart = (tol == null || tol.isEmpty())
                    ? "" : " &nbsp;<font color='#787E88'>(" + tol + ")</font>";
            html = String.format("<html><b>%s:</b> %s%s &nbsp;&ndash;&nbsp; <b>%s</b></html>",
                    name, value, tolPart, st.label);
            label.setForeground(statusColor(st));
        }
        label.setText(html);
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
        for (JLabel l : new JLabel[]{resCtWater, resCtAirOut, resUniformity, resThickness,
                resDistance, resNoise, resCnr, resDPrime, resAuc}) if (l != null) {
            l.setText("-"); l.setForeground(UiKit.MUTED);
        }
    }

    private static void setBusy(boolean busy) {
        analyzeBtn.setEnabled(!busy);
        refreshBtn.setEnabled(!busy);
    }

    private static void status(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private static String safeMessage(Exception ex) {
        Throwable cause = ex.getCause() == null ? ex : ex.getCause();
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
