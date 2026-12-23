package br.rededor.fisicamedica;

import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;

import org.jfree.chart.ChartPanel;

import ij.IJ;

/**
 * Painel da Modulacao de Corrente (TMC) portado do projeto CT_TMC.
 *
 * Calcula, ao longo da serie DICOM ativa, o diametro equivalente de agua (Dw),
 * a corrente (mA) e o ruido em funcao da posicao de mesa, exibindo o grafico
 * (via {@link TmcGraphManager}) e a tabela de dados (via
 * {@link TmcTabelaDadosPanel}).
 *
 * Observacao: o botao "ACR Analysis" do painel original foi removido, pois a
 * analise ACR ja e feita pela aba "CQ ACR" (AcrQcPanel) deste plugin.
 */
public class TmcPanel {

    private static ChartPanel chartPanel;
    static TmcCalc tmcCalc = new TmcCalc();

    private static javax.swing.JLabel lblPatient, lblProtocol, lblPosition, lblKvp, lblThickness,
            lblCtdi, lblDlp;
    private static javax.swing.JLabel resultLabel;
    private static JButton tableButton;

    public static JPanel create() {
        JPanel rightSidePanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.anchor = GridBagConstraints.NORTH;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder("Modulacao de Corrente"));
        addComponents(panel);
        // Largura mínima/preferida fixa para o painel de parâmetros não ser
        // espremido pelo gráfico (a folga vai toda para o gráfico).
        Dimension paramsSize = new Dimension(360, 560);
        panel.setMinimumSize(paramsSize);
        panel.setPreferredSize(paramsSize);

        // Lado direito: resultados em texto (acima) + gráfico (abaixo), como no NPS.
        chartPanel = TmcGraphManager.createChartPanel();
        chartPanel.setMinimumSize(new Dimension(600, 480));
        resultLabel = new javax.swing.JLabel(resultText(null));
        resultLabel.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 13));
        resultLabel.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        JPanel rightSide = new JPanel(new java.awt.BorderLayout(0, 4));
        rightSide.add(resultLabel, java.awt.BorderLayout.NORTH);
        rightSide.add(chartPanel, java.awt.BorderLayout.CENTER);

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0.0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        rightSidePanel.add(panel, gbc);

        gbc.gridx = 1;
        gbc.gridy = 0;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        rightSidePanel.add(rightSide, gbc);

        return rightSidePanel;
    }

    private static void addComponents(JPanel panel) {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.anchor = GridBagConstraints.NORTHWEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Informações DICOM da aquisição (inclui posição do paciente).
        JPanel dicom = buildDicomInfo();
        gbc.gridx = 0;
        gbc.gridy = 0;
        panel.add(dicom, gbc);

        JButton refreshButton = new JButton("Atualizar informações");
        JButton calculateButton = new JButton("Calcular");
        tableButton = new JButton("Tabela de dados");
        tableButton.setEnabled(false);
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.CENTER, 6, 0));
        buttons.add(refreshButton);
        buttons.add(calculateButton);
        buttons.add(tableButton);
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.anchor = GridBagConstraints.CENTER;
        panel.add(buttons, gbc);

        refreshButton.addActionListener(e -> refreshDicomInfo());
        tableButton.addActionListener(e -> openDataTable());
        refreshDicomInfo();
        panel.revalidate();
        panel.repaint();

        calculateButton.addActionListener(e -> {
            try {
                tmcCalc.run();
                updateResults();
                refreshDicomInfo();
                boolean hasData = tmcCalc.Dw != null && tmcCalc.Dw.length > 0;
                tableButton.setEnabled(hasData);
                if (resultLabel != null) resultLabel.setText(resultText(tmcCalc));
                panel.revalidate();
                panel.repaint();
            } catch (NumberFormatException ex) {
                IJ.error("Não foi possível calcular.");
            }
        });
    }

    /** Abre a tabela de dados numa janela separada (como na aba TTF). */
    private static void openDataTable() {
        if (tmcCalc.position == null || tmcCalc.position.length == 0) {
            IJ.error("Rode o cálculo primeiro.");
            return;
        }
        String[] cols = {"Posição (mm)", "Dw (cm)", "mA", "Ruído (SD)"};
        java.util.List<double[]> data = java.util.Arrays.asList(
                tmcCalc.position, tmcCalc.Dw, tmcCalc.mA, tmcCalc.stdev);
        DataTableFrame frame = new DataTableFrame("Modulação de Corrente - Dados", cols, data);
        frame.setVisible(true);
    }

    /** Texto dos resultados do teste de modulação, exibido acima do gráfico. */
    private static String resultText(TmcCalc c) {
        if (c == null || Double.isNaN(c.linSlope)) {
            return "<html><b>ln(mA) × Dw:</b> coef. angular: - &nbsp;|&nbsp; coef. linear: - "
                    + "&nbsp;|&nbsp; R²: - &nbsp;&nbsp;||&nbsp;&nbsp; <b>Coef. espacial:</b> -</html>";
        }
        return String.format(java.util.Locale.US,
                "<html><b>ln(mA) × Dw:</b> coef. angular: %.4f &nbsp;|&nbsp; coef. linear: %.4f "
                + "&nbsp;|&nbsp; R²: %.4f &nbsp;&nbsp;||&nbsp;&nbsp; <b>Coef. espacial:</b> %s</html>",
                c.linSlope, c.linIntercept, c.linR2,
                Double.isNaN(c.spatialCoeffMm) ? "-"
                        : String.format(java.util.Locale.US, "%.2f mm", c.spatialCoeffMm));
    }

    // ------------------------------------------------------------------
    // Informações DICOM da aquisição
    // ------------------------------------------------------------------

    private static JPanel buildDicomInfo() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder("Informações da aquisição (DICOM)"));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 5, 2, 5);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;

        lblPatient = new javax.swing.JLabel("-");
        lblProtocol = new javax.swing.JLabel("-");
        lblPosition = new javax.swing.JLabel("-");
        lblKvp = new javax.swing.JLabel("-");
        lblThickness = new javax.swing.JLabel("-");
        lblCtdi = new javax.swing.JLabel("-");
        lblDlp = new javax.swing.JLabel("-");

        int row = 0;
        row = infoRow(p, g, row, "Paciente / série:", lblPatient);
        row = infoRow(p, g, row, "Protocolo:", lblProtocol);
        row = infoRow(p, g, row, "Posição do paciente:", lblPosition);
        row = infoRow(p, g, row, "kVp:", lblKvp);
        row = infoRow(p, g, row, "Espessura:", lblThickness);
        row = infoRow(p, g, row, "CTDIvol:", lblCtdi);
        infoRow(p, g, row, "DLP:", lblDlp);
        return p;
    }

    private static int infoRow(JPanel p, GridBagConstraints g, int row, String key, javax.swing.JLabel value) {
        g.gridx = 0; g.gridy = row; g.weightx = 0;
        javax.swing.JLabel k = new javax.swing.JLabel(key);
        k.setFont(k.getFont().deriveFont(java.awt.Font.BOLD));
        p.add(k, g);
        g.gridx = 1; g.weightx = 1;
        p.add(value, g);
        return row + 1;
    }

    private static void refreshDicomInfo() {
        SeriesData sd = ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) {
            setInfo("(nenhuma série ativa)", "-", "-", "-", "-", "-", "-");
            return;
        }
        java.io.File f = sd.getFiles().get(0);
        String meta = sd.getMetadata(f);
        String patient = orDash(DicomProcessor.getTag(meta, "0010,0010"));
        String series = orDash(sd.getSeriesDescription());
        String protocol = orDash(DicomProcessor.getTag(meta, "0018,1030"));
        String position = DicomProcessor.getTag(meta, "0018,5100"); // Patient Position
        String kvp = DicomProcessor.getTag(meta, "0018,0060");
        String thick = DicomProcessor.getTag(meta, "0018,0050");

        // CTDIvol/DLP: da própria imagem ou, se ausentes, do Relatório de Dose.
        String ctdi = null, dlp = null, doseSuffix = "";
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

        setInfo(patient + " / " + series, protocol,
                describePatientPosition(position),
                isBlank(kvp) ? "-" : kvp + " kV",
                isBlank(thick) ? "-" : thick + " mm",
                isBlank(ctdi) ? "-" : ctdi + " mGy" + doseSuffix,
                isBlank(dlp) ? "-" : dlp + " mGy·cm" + doseSuffix);
    }

    /** Expande a sigla DICOM de posição do paciente (ex.: FFS -> Feet First Supine). */
    private static String describePatientPosition(String code) {
        if (isBlank(code)) return "-";
        String c = code.trim().toUpperCase(java.util.Locale.US);
        String full;
        switch (c) {
            case "HFS": full = "Head First-Supine"; break;
            case "HFP": full = "Head First-Prone"; break;
            case "HFDR": full = "Head First-Decubitus Right"; break;
            case "HFDL": full = "Head First-Decubitus Left"; break;
            case "FFS": full = "Feet First-Supine"; break;
            case "FFP": full = "Feet First-Prone"; break;
            case "FFDR": full = "Feet First-Decubitus Right"; break;
            case "FFDL": full = "Feet First-Decubitus Left"; break;
            default: return c;
        }
        return c + " (" + full + ")";
    }

    private static void setInfo(String patient, String protocol, String position, String kvp,
                                String thick, String ctdi, String dlp) {
        lblPatient.setText(patient);
        lblProtocol.setText(protocol);
        lblPosition.setText(position);
        lblKvp.setText(kvp);
        lblThickness.setText(thick);
        lblCtdi.setText(ctdi);
        lblDlp.setText(dlp);
    }

    private static boolean isBlank(String s) { return s == null || s.trim().isEmpty(); }
    private static String orDash(String s) { return isBlank(s) ? "-" : s.trim(); }

    private static void updateResults() {
        TmcGraphManager.updateChart(tmcCalc);
    }
}
