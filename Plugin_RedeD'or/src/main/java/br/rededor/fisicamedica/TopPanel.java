package br.rededor.fisicamedica;

import java.awt.BorderLayout;
import java.awt.Dimension;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import ij.plugin.frame.RoiManager;

/**
 * Painel principal que organiza as ferramentas em abas.
 *
 * - "CQ ACR": parâmetros DICOM, resultados gerais e a linha copiável para o Excel.
 * - "Número de CT e Uniformidade": esses dois resultados em texto.
 * - "Ruído": painel NPS (curva, parâmetros no topo, 2D NPS, resultados em texto).
 * - "TTF": painel TTF (curvas por inserto, f50/f10, fatias pré-preenchidas).
 * - "Espessura de corte": perfis das rampas em 4 gráficos + resultados em texto.
 * - "CNR e NPWE": CNR em cima e o índice d' (modelo NPWE) embaixo.
 * - "Modulação de Corrente": teste de TMC.
 */
public class TopPanel {

    public static JPanel create() {
        JPanel rootPanel = new JPanel(new BorderLayout());
        JTabbedPane tabbedPane = new JTabbedPane();

        // Aba principal + abas de detalhe (estas se registram como ouvintes do
        // hub de resultados ao serem criadas).
        JPanel acrQcPanel = AcrQcPanel.create();
        JPanel ctUniformityPanel = CtUniformityTabPanel.create();
        JPanel thicknessPanel = SliceThicknessTabPanel.create();
        JPanel cnrDprimePanel = CnrDPrimeTabPanel.create();

        // Painéis "avançados" promovidos a abas de detalhe (base dos testes).
        JPanel noisePanel = NPSpanel.create();   // Ruído
        JPanel ttfPanel = TtfPanel.create();      // TTF
        JPanel tmcPanel = TmcPanel.create();

        tabbedPane.addTab("CQ ACR", acrQcPanel);
        tabbedPane.addTab("Número de CT e Uniformidade", ctUniformityPanel);
        tabbedPane.addTab("Ruído", noisePanel);
        tabbedPane.addTab("TTF", ttfPanel);
        tabbedPane.addTab("Espessura de corte", thicknessPanel);
        tabbedPane.addTab("CNR e NPWE", cnrDprimePanel);
        tabbedPane.addTab("Modulação de Corrente", tmcPanel);

        rootPanel.add(tabbedPane, BorderLayout.CENTER);
        rootPanel.setPreferredSize(new Dimension(980, 700));

        // ROI Manager sempre visível junto com o plugin.
        SwingUtilities.invokeLater(() -> {
            RoiManager rm = RoiManager.getInstance();
            if (rm == null) rm = new RoiManager();
            rm.setVisible(true);
        });

        return rootPanel;
    }
}
