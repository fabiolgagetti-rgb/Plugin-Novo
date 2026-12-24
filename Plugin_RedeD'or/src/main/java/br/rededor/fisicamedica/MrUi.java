package br.rededor.fisicamedica;

import java.awt.Font;
import javax.swing.JLabel;

/** Pequenos helpers de UI compartilhados pelas abas de detalhe da RM. */
final class MrUi {
    private MrUi() {}

    static JLabel line(String html) {
        JLabel l = new JLabel("<html>" + html + "</html>");
        l.setFont(new Font("SansSerif", Font.PLAIN, 13));
        l.setForeground(UiKit.TEXT);
        l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return l;
    }

    static JLabel muted(String text) {
        JLabel l = UiKit.muted(text);
        l.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return l;
    }

    static String mm(double v) {
        return Double.isNaN(v) ? "N/A" : String.format(java.util.Locale.US, "%.3f mm", v);
    }

    static String num(double v, int dec) {
        return Double.isNaN(v) ? "N/A" : String.format(java.util.Locale.US, "%." + dec + "f", v);
    }

    static String pct(double v) {
        return Double.isNaN(v) ? "N/A" : String.format(java.util.Locale.US, "%.2f%%", v);
    }

    /** Fragmento HTML com o status de conformidade colorido. */
    static String statusHtml(AcrTolerances.Status st) {
        String color;
        switch (st) {
            case CONFORME:     color = "#19783C"; break;   // verde
            case NAO_CONFORME: color = "#AF2D2D"; break;   // vermelho
            default:           color = "#787E88"; break;   // cinza
        }
        return " &ndash; <b><font color='" + color + "'>" + st.label + "</font></b>";
    }
}
