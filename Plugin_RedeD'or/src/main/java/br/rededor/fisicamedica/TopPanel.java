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
 * Aba principal "CQ ACR": parâmetros DICOM, resultados gerais e a tabela de
 * estruturas copiável para o Excel. As demais abas detalham cada teste:
 * Ruído (NPS), Resolução (TTF), Espessura de corte e CNR/d'. As abas TTF, NPS e
 * NPWE originais permanecem como ferramentas avançadas, assim como a de
 * Modulação de Corrente.
 */
public class TopPanel {

    public static JPanel create() {
        JPanel rootPanel = new JPanel(new BorderLayout());
        JTabbedPane tabbedPane = new JTabbedPane();

        // Aba principal + abas de detalhe (estas se registram como ouvintes do
        // hub de resultados ao serem criadas).
        JPanel acrQcPanel = AcrQcPanel.create();
        JPanel noisePanel = NoiseTabPanel.create();
        JPanel resolutionPanel = ResolutionTabPanel.create();
        JPanel thicknessPanel = SliceThicknessTabPanel.create();
        JPanel cnrDprimePanel = CnrDPrimeTabPanel.create();

        // Ferramentas avançadas (painéis originais).
        JPanel ttfPanel = TtfPanel.create();
        JPanel npsPanel = NPSpanel.create();
        JPanel dPrimePanel = DetectabilityIndexPanel.create();
        JPanel tmcPanel = TmcPanel.create();

        tabbedPane.addTab("CQ ACR", acrQcPanel);
        tabbedPane.addTab("Ruído", noisePanel);
        tabbedPane.addTab("Resolução", resolutionPanel);
        tabbedPane.addTab("Espessura de corte", thicknessPanel);
        tabbedPane.addTab("CNR e d'", cnrDprimePanel);
        tabbedPane.addTab("TTF (avançado)", ttfPanel);
        tabbedPane.addTab("NPS (avançado)", npsPanel);
        tabbedPane.addTab("NPWE (avançado)", dPrimePanel);
        tabbedPane.addTab("Modulação de Corrente", tmcPanel);

        rootPanel.add(tabbedPane, BorderLayout.CENTER);
        rootPanel.setPreferredSize(new Dimension(950, 680));

        // ROI Manager sempre visível junto com o plugin.
        SwingUtilities.invokeLater(() -> {
            RoiManager rm = RoiManager.getInstance();
            if (rm == null) rm = new RoiManager();
            rm.setVisible(true);
        });

        return rootPanel;
    }
}
