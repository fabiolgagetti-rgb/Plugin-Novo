package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;

/**
 * Aba "Número de CT e Uniformidade". Exibe, em texto simples, a exatidão do
 * número de CT (materiais) e a uniformidade (centro e periféricos) obtidos na
 * análise do phantom pela aba principal.
 */
public class CtUniformityTabPanel implements AcrResults.Listener {

    private static CtUniformityTabPanel instance;

    private JTextArea ctArea;
    private JTextArea uniformityArea;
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

        JPanel grid = new JPanel(new GridLayout(1, 2, 8, 8));
        grid.setBackground(UiKit.BG);

        ctArea = textArea();
        JPanel ctWrap = new JPanel(new BorderLayout());
        ctWrap.setBorder(BorderFactory.createTitledBorder("Exatidão do número de CT"));
        ctWrap.add(ctArea, BorderLayout.CENTER);

        uniformityArea = textArea();
        JPanel uWrap = new JPanel(new BorderLayout());
        uWrap.setBorder(BorderFactory.createTitledBorder("Uniformidade e ruído"));
        uWrap.add(uniformityArea, BorderLayout.CENTER);

        grid.add(ctWrap);
        grid.add(uWrap);

        root.add(header, BorderLayout.NORTH);
        root.add(grid, BorderLayout.CENTER);
        return root;
    }

    private static JTextArea textArea() {
        JTextArea a = new JTextArea(12, 32);
        a.setEditable(false);
        a.setFont(new Font("Monospaced", Font.PLAIN, 12));
        a.setBackground(Color.WHITE);
        a.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        return a;
    }

    @Override
    public void onResultsUpdated() {
        AcrQcAnalyser.AcrQcResult r = AcrResults.qc();
        if (r == null || !r.found) {
            ctArea.setText("");
            uniformityArea.setText("");
            statusLabel.setText("Análise não disponível.");
            statusLabel.setForeground(UiKit.MUTED);
            return;
        }

        StringBuilder ct = new StringBuilder();
        ct.append("Fatia analisada: ").append(r.ctSlice).append("\n\n");
        appendMeasure(ct, r.water);
        appendMeasure(ct, r.bone);
        appendMeasure(ct, r.airIn);
        appendMeasure(ct, r.airOut);
        appendMeasure(ct, r.poly);
        appendMeasure(ct, r.acrylic);
        ctArea.setText(ct.toString());

        StringBuilder u = new StringBuilder();
        u.append("Fatia analisada: ").append(r.uniformitySlice).append("\n\n");
        appendMeasure(u, r.uCenter);
        appendMeasure(u, r.uTop);
        appendMeasure(u, r.uRight);
        appendMeasure(u, r.uBottom);
        appendMeasure(u, r.uLeft);
        u.append('\n');
        u.append("Maior diferença (centro-perif.): ")
         .append(fmt(r.maxUniformityDiff, "HU")).append('\n');
        u.append("Ruído (SD do centro): ").append(fmt(r.noise, "HU")).append('\n');
        uniformityArea.setText(u.toString());

        statusLabel.setText("Resultado da análise do phantom.");
        statusLabel.setForeground(UiKit.OK);
    }

    private static void appendMeasure(StringBuilder sb, AcrQcAnalyser.Measure m) {
        if (m == null) return;
        if (!m.valid) {
            sb.append(String.format("%-14s: N/A%n", m.label));
        } else {
            sb.append(String.format(Locale.US, "%-14s: %.2f HU  (SD %.2f)%n", m.label, m.mean, m.sd));
        }
    }

    private static String fmt(double v, String unit) {
        if (Double.isNaN(v)) return "N/A";
        return String.format(Locale.US, "%.2f %s", v, unit).trim();
    }
}
