package br.rededor.fisicamedica;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;

/**
 * Conjunto de abas da modalidade Ressonância Magnética (super-aba "Ressonância").
 * Começa com a aba principal "CQ ACR RM" e a aba de "Espessura de corte"; os
 * demais testes (posição de corte, geometria, uniformidade) entram aqui.
 */
public class MrTopPanel {

    public static JPanel create() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("CQ ACR RM", MrAcrPanel.create());
        tabs.addTab("Espessura de corte", MrSliceThicknessTabPanel.create());
        tabs.addTab("Posição de corte", MrPositionTabPanel.create());
        tabs.addTab("Exatidão geométrica", MrGeometryTabPanel.create());
        tabs.addTab("Uniformidade e ghosting", MrUniformityTabPanel.create());

        JPanel root = new JPanel(new java.awt.BorderLayout());
        root.add(tabs, java.awt.BorderLayout.CENTER);
        return root;
    }
}
