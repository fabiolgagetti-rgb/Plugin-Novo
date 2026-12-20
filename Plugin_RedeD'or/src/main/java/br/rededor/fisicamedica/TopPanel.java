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
        tabbedPane.addTab("Ruído|NPS", noisePanel);
        tabbedPane.addTab("TTF", ttfPanel);
        tabbedPane.addTab("Espessura de corte", thicknessPanel);
        tabbedPane.addTab("CNR e NPWE", cnrDprimePanel);
        tabbedPane.addTab("Modulação de Corrente", tmcPanel);

        // Super-abas por modalidade. As abas de TC ficam dentro de "Tomografia";
        // "Ressonância" fica reservada para a futura análise de RM.
        JTabbedPane modalityPane = new JTabbedPane();
        modalityPane.addTab("Tomografia", tabbedPane);
        modalityPane.addTab("Ressonância", buildRessonanciaPlaceholder());

        rootPanel.add(modalityPane, BorderLayout.CENTER);
        rootPanel.setPreferredSize(new Dimension(980, 700));

        // ROI Manager sempre visível junto com o plugin.
        SwingUtilities.invokeLater(() -> {
            RoiManager rm = RoiManager.getInstance();
            if (rm == null) rm = new RoiManager();
            rm.setVisible(true);
        });

        return rootPanel;
    }

    /** Placeholder da super-aba Ressonância (análise de RM a implementar). */
    private static JPanel buildRessonanciaPlaceholder() {
        JPanel p = new JPanel(new BorderLayout());
        javax.swing.JLabel l = new javax.swing.JLabel(
                "Análise de Ressonância Magnética (a implementar).", javax.swing.SwingConstants.CENTER);
        l.setForeground(UiKit.MUTED);
        p.add(l, BorderLayout.CENTER);
        return p;
    }
}
