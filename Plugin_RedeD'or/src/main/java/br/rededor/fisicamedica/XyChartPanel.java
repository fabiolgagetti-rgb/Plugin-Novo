package br.rededor.fisicamedica;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;

import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

/**
 * ChartPanel XY reutilizavel para curvas das abas de CQ (NPS, TTF, perfis de
 * rampa). Estilo limpo: linhas finas, sem marcadores, cores consistentes.
 */
class XyChartPanel extends ChartPanel {

    private static final long serialVersionUID = 1L;

    private static final Color[] PALETTE = {
        new Color(38, 92, 162),   // azul
        new Color(205, 60, 55),   // vermelho
        new Color(35, 140, 80),   // verde
        new Color(170, 110, 20),  // ambar
        new Color(120, 70, 165),  // roxo
        new Color(20, 150, 160)   // ciano
    };

    private final String xLabel;
    private final String yLabel;

    XyChartPanel(String title, String xLabel, String yLabel) {
        super(ChartFactory.createXYLineChart(title, xLabel, yLabel,
                new XYSeriesCollection(), PlotOrientation.VERTICAL, true, true, false));
        this.xLabel = xLabel;
        this.yLabel = yLabel;
        setPreferredSize(new Dimension(520, 320));
        style(getChart());
    }

    /** Define as séries a exibir. Cada Series vira uma curva com cor própria. */
    void setSeries(java.util.List<Series> seriesList) {
        XYSeriesCollection dataset = new XYSeriesCollection();
        for (Series s : seriesList) {
            XYSeries xy = new XYSeries(s.name, false, true);
            int n = Math.min(s.x.length, s.y.length);
            for (int i = 0; i < n; i++) {
                if (Double.isNaN(s.y[i]) || Double.isNaN(s.x[i])) continue;
                xy.add(s.x[i], s.y[i]);
            }
            dataset.addSeries(xy);
        }
        JFreeChart chart = ChartFactory.createXYLineChart(
                null, xLabel, yLabel, dataset, PlotOrientation.VERTICAL, true, true, false);
        style(chart);
        XYPlot plot = chart.getXYPlot();
        XYLineAndShapeRenderer r = new XYLineAndShapeRenderer(true, false);
        for (int i = 0; i < seriesList.size(); i++) {
            r.setSeriesPaint(i, PALETTE[i % PALETTE.length]);
            r.setSeriesStroke(i, new BasicStroke(1.6f));
        }
        plot.setRenderer(r);
        setChart(chart);
    }

    void clear() {
        setSeries(java.util.Collections.<Series>emptyList());
    }

    private static void style(JFreeChart chart) {
        chart.setBackgroundPaint(Color.WHITE);
        XYPlot plot = chart.getXYPlot();
        plot.setBackgroundPaint(Color.WHITE);
        plot.setDomainGridlinePaint(new Color(225, 228, 232));
        plot.setRangeGridlinePaint(new Color(225, 228, 232));
        plot.setOutlinePaint(new Color(210, 215, 222));
        // Eixo Y auto-escala aos dados (NÃO força o zero): sinais de RM têm
        // offset grande (~33000) e pouca modulação; incluir o zero achataria a
        // curva. Uma pequena margem deixa a curva respirável.
        org.jfree.chart.axis.NumberAxis yAxis = (org.jfree.chart.axis.NumberAxis) plot.getRangeAxis();
        yAxis.setAutoRangeIncludesZero(false);
        yAxis.setAutoRangeStickyZero(false);
        yAxis.setUpperMargin(0.08);
        yAxis.setLowerMargin(0.08);
    }

    /** Uma curva (nome + pares x,y). */
    static class Series {
        final String name;
        final double[] x;
        final double[] y;
        Series(String name, double[] x, double[] y) { this.name = name; this.x = x; this.y = y; }
    }
}
