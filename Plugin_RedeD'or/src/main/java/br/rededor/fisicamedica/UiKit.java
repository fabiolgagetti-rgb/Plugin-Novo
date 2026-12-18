package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.Border;

/**
 * Pequeno kit de interface para dar aparencia limpa e consistente as abas de
 * controle de qualidade (cards, secoes, cores e fontes padronizadas).
 */
final class UiKit {

    private UiKit() {}

    // Paleta
    static final Color BG = new Color(247, 248, 250);
    static final Color CARD_BG = Color.WHITE;
    static final Color CARD_BORDER = new Color(210, 215, 222);
    static final Color ACCENT = new Color(38, 92, 162);
    static final Color TEXT = new Color(40, 44, 52);
    static final Color MUTED = new Color(120, 126, 136);
    static final Color OK = new Color(25, 120, 60);
    static final Color WARN = new Color(185, 110, 20);
    static final Color ERR = new Color(175, 45, 45);

    // Fontes
    static final Font TITLE = new Font("SansSerif", Font.BOLD, 13);
    static final Font CARD_CAPTION = new Font("SansSerif", Font.PLAIN, 11);
    static final Font CARD_VALUE = new Font("SansSerif", Font.BOLD, 17);
    static final Font LABEL = new Font("SansSerif", Font.PLAIN, 12);
    static final Font LABEL_BOLD = new Font("SansSerif", Font.BOLD, 12);
    static final Font MONO = new Font("Monospaced", Font.PLAIN, 11);

    /** Painel de seção com título em borda, fundo claro. */
    static JPanel section(String title) {
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBackground(BG);
        Border line = BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(CARD_BORDER), title);
        p.setBorder(BorderFactory.createCompoundBorder(line,
                BorderFactory.createEmptyBorder(6, 8, 8, 8)));
        return p;
    }

    /** Card compacto com legenda em cima e valor em destaque. */
    static final class Card extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JLabel value = new JLabel("-");

        Card(String caption) {
            super(new BorderLayout(2, 2));
            setBackground(CARD_BG);
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(CARD_BORDER),
                    BorderFactory.createEmptyBorder(7, 10, 8, 10)));
            JLabel cap = new JLabel(caption);
            cap.setFont(CARD_CAPTION);
            cap.setForeground(MUTED);
            value.setFont(CARD_VALUE);
            value.setForeground(TEXT);
            add(cap, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
        }

        void set(String text) { value.setText(text == null || text.isEmpty() ? "-" : text); }

        void set(String text, Color color) {
            set(text);
            value.setForeground(color == null ? TEXT : color);
        }
    }

    /** Linha de cards uniformes. */
    static JPanel cardRow(Card... cards) {
        JPanel row = new JPanel(new GridLayout(1, cards.length, 8, 0));
        row.setBackground(BG);
        for (Card c : cards) row.add(c);
        return row;
    }

    /** Grade de cards (linhas x colunas). */
    static JPanel cardGrid(int rows, int cols, Card... cards) {
        JPanel grid = new JPanel(new GridLayout(rows, cols, 8, 8));
        grid.setBackground(BG);
        for (Card c : cards) grid.add(c);
        return grid;
    }

    /** Rótulo-valor em par (chave em negrito, valor normal) usado em listas. */
    static JPanel keyValue(String key, JLabel valueLabel) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.setBackground(BG);
        JLabel k = new JLabel(key);
        k.setFont(LABEL_BOLD);
        k.setForeground(TEXT);
        valueLabel.setFont(LABEL);
        valueLabel.setForeground(TEXT);
        p.add(k, BorderLayout.WEST);
        p.add(valueLabel, BorderLayout.CENTER);
        return p;
    }

    static JLabel value() {
        JLabel l = new JLabel("-");
        l.setFont(LABEL);
        l.setForeground(TEXT);
        return l;
    }

    static JLabel title(String text) {
        JLabel l = new JLabel(text);
        l.setFont(TITLE);
        l.setForeground(ACCENT);
        return l;
    }

    static JLabel muted(String text) {
        JLabel l = new JLabel(text);
        l.setFont(LABEL);
        l.setForeground(MUTED);
        return l;
    }

    static void constrainHeight(JComponent c, int max) {
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, max));
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    static String fmt(double v, int decimals, String unit) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "-";
        String s = String.format(java.util.Locale.US, "%." + decimals + "f", v);
        return unit == null || unit.isEmpty() ? s : s + " " + unit;
    }
}
