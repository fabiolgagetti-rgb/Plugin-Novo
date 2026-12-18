package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.FlowLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/**
 * Aba "CNR e d'". Em cima, o CNR da estrutura de baixo contraste do ACR
 * (cilindro de 25 mm; ROI de medida menor que a estrutura), com parâmetro de
 * fatia e resultado em texto. Embaixo, o painel NPWE avançado (parâmetros da
 * tarefa + eye filter, pré-preenchidos e ajustáveis, resultado de d'/AUC e o
 * botão de visualização da tarefa).
 */
public class CnrDPrimeTabPanel implements AcrResults.Listener {

    private static CnrDPrimeTabPanel instance;

    private JTextField sliceField;
    private JLabel statusLabel;
    private JLabel cnrLabel;
    private JButton analyzeBtn;

    public static JPanel create() {
        instance = new CnrDPrimeTabPanel();
        AcrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // --- Seção CNR (topo) ---
        JPanel cnrSection = new JPanel(new BorderLayout(6, 6));
        cnrSection.setBackground(UiKit.BG);
        cnrSection.setBorder(BorderFactory.createTitledBorder(
                "Baixo contraste / CNR (cilindro de 25 mm de diâmetro)"));

        JPanel cnrParams = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        cnrParams.setBackground(UiKit.BG);
        sliceField = new JTextField("", 6);
        analyzeBtn = new JButton("Analisar");
        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        cnrParams.add(bold("Fatia:"));
        cnrParams.add(sliceField);
        cnrParams.add(analyzeBtn);
        cnrParams.add(statusLabel);
        analyzeBtn.addActionListener(e -> analyzeCnr());

        cnrLabel = new JLabel("Fatia: -   |   Sinal: -   |   Fundo: -   |   CNR: -");
        cnrLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        cnrLabel.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        cnrSection.add(cnrParams, BorderLayout.NORTH);
        cnrSection.add(cnrLabel, BorderLayout.CENTER);

        // --- Seção d' (NPWE avançado, embaixo) ---
        JPanel dprimeSection = new JPanel(new BorderLayout());
        dprimeSection.setBorder(BorderFactory.createTitledBorder(
                "Índice de detectabilidade d' (modelo NPWE)"));
        dprimeSection.add(DetectabilityIndexPanel.create(), BorderLayout.CENTER);

        root.add(cnrSection, BorderLayout.NORTH);
        root.add(dprimeSection, BorderLayout.CENTER);
        return root;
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
        if (qc != null && qc.lowContrastSlice > 0) sliceField.setText(String.valueOf(qc.lowContrastSlice));
        displayCnr(qc, "Resultado da análise do phantom.");
    }

    private void analyzeCnr() {
        final SeriesData sd = AcrResults.series() != null
                ? AcrResults.series() : ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) { setStatus("Nenhuma série ativa.", UiKit.ERR); return; }
        final int slice;
        try {
            String t = sliceField.getText().trim();
            slice = t.isEmpty() ? -1 : Integer.parseInt(t);
        } catch (Exception ex) { setStatus("Fatia inválida.", UiKit.ERR); return; }

        analyzeBtn.setEnabled(false);
        setStatus("Analisando CNR...", UiKit.ACCENT);
        new SwingWorker<AcrQcAnalyser.AcrQcResult, Void>() {
            @Override protected AcrQcAnalyser.AcrQcResult doInBackground() {
                return AcrQcAnalyser.reanalyzeLowContrast(sd, slice);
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
                        shared.lcSignal = res.lcSignal;
                        shared.lcBackground = res.lcBackground;
                        shared.cnr = res.cnr;
                        shared.lowContrastSlice = res.lowContrastSlice;
                    }
                    displayCnr(res, "Análise concluída. ROIs atualizadas.");
                    RoiPublisher.removeByTestMarker("CNR");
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

    private void displayCnr(AcrQcAnalyser.AcrQcResult qc, String okStatus) {
        if (qc == null) {
            cnrLabel.setText("Fatia: -   |   Sinal: -   |   Fundo: -   |   CNR: -");
            return;
        }
        cnrLabel.setText(String.format(java.util.Locale.US,
                "<html>Fatia: %s &nbsp;|&nbsp; Sinal (massa): %s &nbsp;|&nbsp; Fundo: %s &nbsp;|&nbsp; "
                + "<b>CNR: %s</b> &nbsp;|&nbsp; Tolerância: sem limite (IN 93)</html>",
                qc.lowContrastSlice > 0 ? String.valueOf(qc.lowContrastSlice) : "-",
                measure(qc.lcSignal), measure(qc.lcBackground),
                Double.isNaN(qc.cnr) ? "N/A"
                        : String.format(java.util.Locale.US, "%.2f", qc.cnr)));
        cnrLabel.setForeground(UiKit.TEXT);
        setStatus(okStatus, UiKit.OK);
    }

    private static String measure(AcrQcAnalyser.Measure m) {
        if (m == null || !m.valid) return "N/A";
        return String.format(java.util.Locale.US, "%.2f HU  (SD %.2f)", m.mean, m.sd);
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }
}
