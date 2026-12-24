package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Font;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Aba "Espessura de corte" da Ressonância. Mostra, por conjunto (TE curto/longo
 * ou série única), a espessura de corte do ACR e as FWHM das rampas superior e
 * inferior, em texto no próprio painel.
 */
public class MrSliceThicknessTabPanel implements MrResults.Listener {

    private static MrSliceThicknessTabPanel instance;
    private JPanel box;

    public static JPanel create() {
        instance = new MrSliceThicknessTabPanel();
        MrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel section = UiKit.section("Espessura de corte (fatia 1)");
        box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBackground(UiKit.BG);
        box.add(muted("Aguardando análise da série de RM."));
        section.add(box, BorderLayout.CENTER);
        root.add(section, BorderLayout.CENTER);
        return root;
    }

    @Override
    public void onMrResultsUpdated() {
        box.removeAll();
        List<MrAcrAnalyser.MrResult> res = MrResults.results();
        if (res == null || res.isEmpty()) {
            box.add(muted("Análise não disponível."));
        } else {
            for (MrAcrAnalyser.MrResult r : res) {
                String head = r.label.isEmpty() ? "Série" : r.label;
                if (!r.found) { box.add(line("<b>" + head + ":</b> " + r.message)); continue; }
                box.add(line("<b>" + head + "</b>"));
                box.add(line("&nbsp;&nbsp;Pico rampa superior: " + fmt(r.maxSup, "")));
                box.add(line("&nbsp;&nbsp;FWHM rampa superior: " + fmt(r.fwhmSupMm, "mm")));
                box.add(line("&nbsp;&nbsp;Pico rampa inferior: " + fmt(r.maxInf, "")));
                box.add(line("&nbsp;&nbsp;FWHM rampa inferior: " + fmt(r.fwhmInfMm, "mm")));
                box.add(line("&nbsp;&nbsp;<b>Espessura de corte: " + fmt(r.sliceThicknessMm, "mm") + "</b>"));
                box.add(javax.swing.Box.createVerticalStrut(6));
            }
        }
        box.revalidate();
        box.repaint();
    }

    private static JLabel line(String html) {
        JLabel l = new JLabel("<html>" + html + "</html>");
        l.setFont(new Font("SansSerif", Font.PLAIN, 13));
        l.setForeground(UiKit.TEXT);
        l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return l;
    }

    private static JLabel muted(String text) {
        JLabel l = UiKit.muted(text);
        l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return l;
    }

    private static String fmt(double v, String unit) {
        if (Double.isNaN(v)) return "N/A";
        return String.format(java.util.Locale.US, "%.3f %s", v, unit).trim();
    }
}
