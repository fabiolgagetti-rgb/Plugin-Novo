package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingWorker;

/**
 * Aba "CNR e d'". Mostra o CNR medido na estrutura de baixo contraste (cilindro
 * de 25 mm de diâmetro do ACR; ROI de medida menor que a estrutura) e o índice
 * de detectabilidade d' / AUC para a tarefa de 6 mm de diâmetro e 6 HU.
 *
 * O CNR é reanalisável por seleção de fatia. O d' NÃO é recalculado aqui porque
 * depende das análises de TTF e NPS; ele reflete o último valor do pipeline.
 */
public class CnrDPrimeTabPanel implements AcrResults.Listener {

    private static CnrDPrimeTabPanel instance;

    private JTextField sliceField;
    private JLabel statusLabel, signalValue, backgroundValue, taskValue, sliceCnrValue;
    private UiKit.Card cardCnr, cardDPrime, cardAuc;
    private JButton reanalyzeBtn;

    public static JPanel create() {
        instance = new CnrDPrimeTabPanel();
        AcrResults.addListener(instance);
        return instance.build();
    }

    private JPanel build() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UiKit.BG);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBackground(UiKit.BG);
        content.add(buildCards());
        content.add(Box.createVerticalStrut(8));
        content.add(buildCnrSection());
        content.add(Box.createVerticalStrut(8));
        content.add(buildDPrimeSection());
        content.add(Box.createVerticalGlue());

        root.add(content, BorderLayout.CENTER);
        return root;
    }

    private JPanel buildCards() {
        JPanel section = UiKit.section("Resumo");
        UiKit.constrainHeight(section, 110);
        cardCnr = new UiKit.Card("CNR (baixo contraste)");
        cardDPrime = new UiKit.Card("Índice d′ (NPWE)");
        cardAuc = new UiKit.Card("AUC");
        section.add(UiKit.cardRow(cardCnr, cardDPrime, cardAuc), BorderLayout.CENTER);
        return section;
    }

    private JPanel buildCnrSection() {
        JPanel section = UiKit.section("Baixo contraste / CNR (cilindro de 25 mm de diâmetro)");
        UiKit.constrainHeight(section, 150);

        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 6, 2, 16);
        g.anchor = GridBagConstraints.WEST;

        signalValue = UiKit.value();
        backgroundValue = UiKit.value();
        sliceCnrValue = UiKit.value();
        g.gridx = 0; g.gridy = 0; grid.add(UiKit.keyValue("Sinal (massa):", signalValue), g);
        g.gridx = 1; grid.add(UiKit.keyValue("Fundo:", backgroundValue), g);
        g.gridx = 2; grid.add(UiKit.keyValue("Fatia:", sliceCnrValue), g);

        sliceField = new JTextField("", 6);
        reanalyzeBtn = new JButton("Reanalisar CNR");
        statusLabel = UiKit.muted("Aguardando análise do phantom ACR.");
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setBackground(UiKit.BG);
        actions.add(bold("Fatia (vazio = auto):"));
        actions.add(sliceField);
        actions.add(reanalyzeBtn);
        actions.add(statusLabel);
        g.gridx = 0; g.gridy = 1; g.gridwidth = 3;
        grid.add(actions, g);

        reanalyzeBtn.addActionListener(e -> reanalyze());
        section.add(grid, BorderLayout.CENTER);
        return section;
    }

    private JPanel buildDPrimeSection() {
        JPanel section = UiKit.section("Índice de detectabilidade d′ (tarefa 6 mm de diâmetro, 6 HU)");
        UiKit.constrainHeight(section, 90);
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setBackground(UiKit.BG);
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 6, 2, 16);
        g.anchor = GridBagConstraints.WEST;
        taskValue = UiKit.value();
        g.gridx = 0; g.gridy = 0; grid.add(UiKit.keyValue("Tarefa:", taskValue), g);
        g.gridx = 1; grid.add(UiKit.muted(
                "d′ calculado a partir da TTF e da NPS (reanalise nas abas Resolução e Ruído)."), g);
        section.add(grid, BorderLayout.CENTER);
        return section;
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
        if (qc != null && qc.lowContrastSlice > 0) {
            sliceField.setText(String.valueOf(qc.lowContrastSlice));
        }
        display("Resultado da análise do phantom.");
    }

    private void reanalyze() {
        final SeriesData sd = AcrResults.series() != null
                ? AcrResults.series() : ImageOpener.getActiveSeriesData();
        if (sd == null || sd.getFiles().isEmpty()) {
            setStatus("Nenhuma série ativa.", UiKit.ERR);
            return;
        }
        final int slice;
        try {
            String t = sliceField.getText().trim();
            slice = t.isEmpty() ? -1 : Integer.parseInt(t);
        } catch (Exception ex) {
            setStatus("Fatia inválida.", UiKit.ERR);
            return;
        }
        reanalyzeBtn.setEnabled(false);
        setStatus("Reanalisando CNR...", UiKit.ACCENT);
        new SwingWorker<AcrQcAnalyser.AcrQcResult, Void>() {
            @Override
            protected AcrQcAnalyser.AcrQcResult doInBackground() {
                return AcrQcAnalyser.reanalyzeLowContrast(sd, slice);
            }
            @Override
            protected void done() {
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
                    display("Reanálise concluída. ROIs atualizadas.");
                    RoiPublisher.removeByTestMarker("CNR");
                    RoiPublisher.publish(
                            AcrResults.image() != null ? AcrResults.image() : ImageOpener.getActiveImagePlus(),
                            res.rois);
                } catch (Exception ex) {
                    setStatus("Erro: " + ex.getMessage(), UiKit.ERR);
                } finally {
                    reanalyzeBtn.setEnabled(true);
                }
            }
        }.execute();
    }

    private void display(String okStatus) {
        AcrQcAnalyser.AcrQcResult qc = AcrResults.qc();
        AcrQcAnalyser.ImageQualityResult iq = AcrResults.iq();

        if (qc != null) {
            cardCnr.set(UiKit.fmt(qc.cnr, 2, null));
            signalValue.setText(measure(qc.lcSignal));
            backgroundValue.setText(measure(qc.lcBackground));
            sliceCnrValue.setText(qc.lowContrastSlice > 0 ? String.valueOf(qc.lowContrastSlice) : "-");
        } else {
            cardCnr.set("-"); signalValue.setText("-"); backgroundValue.setText("-"); sliceCnrValue.setText("-");
        }
        if (iq != null) {
            cardDPrime.set(UiKit.fmt(iq.dPrime, 3, null));
            cardAuc.set(UiKit.fmt(iq.auc, 3, null));
            taskValue.setText(String.format(java.util.Locale.US,
                    "%.0f mm de diâmetro, %.0f HU", iq.taskRadiusMm * 2, iq.taskContrastHU));
        } else {
            cardDPrime.set("-"); cardAuc.set("-"); taskValue.setText("6 mm de diâmetro, 6 HU");
        }
        setStatus(okStatus, UiKit.OK);
    }

    private static String measure(AcrQcAnalyser.Measure m) {
        if (m == null || !m.valid) return "-";
        return String.format(java.util.Locale.US, "%.2f ± %.2f HU", m.mean, m.sd);
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }
}
