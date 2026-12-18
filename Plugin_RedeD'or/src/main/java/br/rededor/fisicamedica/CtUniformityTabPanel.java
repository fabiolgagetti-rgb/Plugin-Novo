package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * Aba "Número de CT e Uniformidade".
 *
 * Exatidão do número de CT: tabela com o valor esperado (referência ACR 2017,
 * Módulo 1) e o valor medido por material, com o intervalo aceitável e o
 * resultado de conformidade. Uniformidade: diferença centro-periferia e ruído,
 * avaliados pela tolerância da IN nº 93/2021. Resultados escritos no painel.
 */
public class CtUniformityTabPanel implements AcrResults.Listener {

    private static CtUniformityTabPanel instance;

    private DefaultTableModel ctModel;
    private JTable ctTable;
    private JLabel ctSliceLabel;
    private JLabel uSliceLabel;
    private JLabel[] uLines;
    private JLabel uDiffLine;
    private JLabel noiseLine;
    private JLabel statusLabel;

    public static JPanel create() {
        instance = new CtUniformityTabPanel();
        AcrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UiKit.BG);
        header.add(statusLabel, BorderLayout.WEST);

        root.add(header, BorderLayout.NORTH);
        root.add(buildCt(), BorderLayout.CENTER);
        root.add(buildUniformity(), BorderLayout.SOUTH);
        return root;
    }

    // ------------------------------------------------------------------
    // Exatidão do número de CT (referência ACR 2017 vs. medido)
    // ------------------------------------------------------------------

    private JPanel buildCt() {
        JPanel section = UiKit.section("Exatidão do número de CT (referência ACR 2017 vs. medido)");
        ctSliceLabel = UiKit.muted("Fatia analisada: -");

        String[] cols = {"Material", "Esperado (ACR 2017)", "Intervalo aceitável",
                "Medido", "SD", "Conformidade"};
        ctModel = new DefaultTableModel(cols, 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        ctTable = new JTable(ctModel);
        ctTable.setRowHeight(22);
        ctTable.setFont(new Font("SansSerif", Font.PLAIN, 12));
        ctTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 12));
        ctTable.setFillsViewportHeight(true);
        // Colore a célula de conformidade.
        ctTable.getColumnModel().getColumn(5).setCellRenderer(new DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;
            @Override public Component getTableCellRendererComponent(JTable t, Object v,
                    boolean sel, boolean foc, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, foc, row, col);
                String s = String.valueOf(v);
                if (AcrTolerances.Status.CONFORME.label.equals(s)) c.setForeground(UiKit.OK);
                else if (AcrTolerances.Status.NAO_CONFORME.label.equals(s)) c.setForeground(UiKit.ERR);
                else c.setForeground(UiKit.MUTED);
                return c;
            }
        });

        JScrollPane sp = new JScrollPane(ctTable);
        sp.setPreferredSize(new java.awt.Dimension(900, 170));

        JPanel wrap = new JPanel(new BorderLayout(0, 6));
        wrap.setBackground(UiKit.BG);
        wrap.add(ctSliceLabel, BorderLayout.NORTH);
        wrap.add(sp, BorderLayout.CENTER);
        section.add(wrap, BorderLayout.CENTER);
        return section;
    }

    // ------------------------------------------------------------------
    // Uniformidade e ruído
    // ------------------------------------------------------------------

    private JPanel buildUniformity() {
        JPanel section = UiKit.section("Uniformidade e ruído (tolerância IN nº 93/2021)");
        uSliceLabel = UiKit.muted("Fatia analisada: -");

        uLines = new JLabel[5];
        for (int i = 0; i < uLines.length; i++) uLines[i] = line();
        uDiffLine = line();
        noiseLine = line();

        JPanel lines = new JPanel();
        lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
        lines.setBackground(UiKit.BG);
        lines.add(uSliceLabel);
        lines.add(javax.swing.Box.createVerticalStrut(4));
        for (JLabel l : uLines) { l.setAlignmentX(Component.LEFT_ALIGNMENT); lines.add(l); }
        lines.add(javax.swing.Box.createVerticalStrut(4));
        uDiffLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        noiseLine.setAlignmentX(Component.LEFT_ALIGNMENT);
        lines.add(uDiffLine);
        lines.add(noiseLine);

        section.add(lines, BorderLayout.CENTER);
        return section;
    }

    private static JLabel line() {
        JLabel l = new JLabel("-");
        l.setFont(new Font("SansSerif", Font.PLAIN, 13));
        l.setForeground(UiKit.TEXT);
        return l;
    }

    // ------------------------------------------------------------------
    // Atualização
    // ------------------------------------------------------------------

    @Override
    public void onResultsUpdated() {
        AcrQcAnalyser.AcrQcResult r = AcrResults.qc();
        if (r == null || !r.found) {
            ctModel.setRowCount(0);
            ctSliceLabel.setText("Fatia analisada: -");
            uSliceLabel.setText("Fatia analisada: -");
            for (JLabel l : uLines) l.setText("-");
            uDiffLine.setText("-");
            noiseLine.setText("-");
            statusLabel.setText("Análise não disponível.");
            statusLabel.setForeground(UiKit.MUTED);
            return;
        }

        ctSliceLabel.setText("Fatia analisada: " + r.ctSlice);
        ctModel.setRowCount(0);
        addCtRow(AcrTolerances.WATER,   r.water);
        addCtRow(AcrTolerances.POLY,    r.poly);
        addCtRow(AcrTolerances.ACRYLIC, r.acrylic);
        addCtRow(AcrTolerances.BONE,    r.bone);
        addCtRow(AcrTolerances.AIR,     airMeasure(r));

        uSliceLabel.setText("Fatia analisada: " + r.uniformitySlice);
        uLines[0].setText(uniformityText(r.uCenter));
        uLines[1].setText(uniformityText(r.uTop));
        uLines[2].setText(uniformityText(r.uRight));
        uLines[3].setText(uniformityText(r.uBottom));
        uLines[4].setText(uniformityText(r.uLeft));

        AcrTolerances.Status stUni = AcrTolerances.evalUniformity(r.maxUniformityDiff);
        uDiffLine.setText(String.format(
                "<html><b>Maior diferença (centro-periferia):</b> %s "
                + "&nbsp;<font color='#787E88'>(tol. IN 93: ≤ %.1f HU)</font> &nbsp;&ndash;&nbsp; <b>%s</b></html>",
                fmt(r.maxUniformityDiff, "HU"), AcrTolerances.UNIFORMITY_MAX_DIFF_HU, stUni.label));
        uDiffLine.setForeground(statusColor(stUni));

        noiseLine.setText(String.format(
                "<html><b>Ruído (SD do centro):</b> %s "
                + "&nbsp;<font color='#787E88'>(sem limite único na IN 93)</font></html>",
                fmt(r.noise, "HU")));
        noiseLine.setForeground(UiKit.TEXT);

        statusLabel.setText("Resultado da análise do phantom.");
        statusLabel.setForeground(UiKit.OK);
    }

    private void addCtRow(AcrTolerances.CtRef ref, AcrQcAnalyser.Measure m) {
        double measured = (m != null && m.valid) ? m.mean : Double.NaN;
        double sd = (m != null && m.valid) ? m.sd : Double.NaN;
        AcrTolerances.Status st = AcrTolerances.evalCtNumber(ref, measured);
        ctModel.addRow(new Object[]{
                ref.material,
                String.format(Locale.US, "%.0f HU", ref.nominal),
                String.format(Locale.US, "%.0f a %.0f HU", ref.min, ref.max),
                Double.isNaN(measured) ? "N/A" : String.format(Locale.US, "%.2f HU", measured),
                Double.isNaN(sd) ? "-" : String.format(Locale.US, "%.2f", sd),
                st.label
        });
    }

    /** O ar interno é o representante do material "ar" do Módulo 1. */
    private static AcrQcAnalyser.Measure airMeasure(AcrQcAnalyser.AcrQcResult r) {
        if (r.airIn != null && r.airIn.valid) return r.airIn;
        return r.airOut;
    }

    private static String uniformityText(AcrQcAnalyser.Measure m) {
        if (m == null) return "-";
        if (!m.valid) return String.format("<html><b>%s:</b> N/A</html>", m.label);
        return String.format(Locale.US,
                "<html><b>%s:</b> %.2f HU &nbsp;(SD %.2f)</html>", m.label, m.mean, m.sd);
    }

    private static Color statusColor(AcrTolerances.Status st) {
        switch (st) {
            case CONFORME: return UiKit.OK;
            case NAO_CONFORME: return UiKit.ERR;
            default: return UiKit.MUTED;
        }
    }

    private static String fmt(double v, String unit) {
        if (Double.isNaN(v)) return "N/A";
        return String.format(Locale.US, "%.2f %s", v, unit).trim();
    }
}
