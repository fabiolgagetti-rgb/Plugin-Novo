package br.rededor.fisicamedica;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.Line;
import ij.gui.Roi;
import ij.measure.Calibration;
import ij.process.AutoThresholder;
import ij.process.ImageProcessor;
import ij.process.ImageStatistics;

/**
 * Motor de análise do phantom ACR de Ressonância Magnética.
 *
 * Porta a macro original de CQ RMN para Java, com detecção de estruturas mais
 * robusta. Trabalha internamente em pixels e converte para mm usando a
 * calibração (pixelWidth/pixelHeight separados). Preserva a imagem original:
 * todas as operações (rotação, limiar) são feitas numa cópia de processamento.
 *
 * Esta primeira etapa cobre:
 *  - carregamento da série e separação por TE (quando 22 fatias = 2 ecos
 *    intercalados, fatias ímpares = TE curto, pares = TE longo);
 *  - detecção do contorno/orientação do phantom;
 *  - teste de Espessura de corte (fatia 1).
 *
 * Os demais testes (posição de corte, geometria, uniformidade/ghosting) serão
 * adicionados reaproveitando esta base.
 */
public class MrAcrAnalyser {

    // Nominais do phantom ACR de RM (usados só como referência/validação).
    static final double RAMP_ANGLE_FACTOR = 10.0; // espessura = 0.2 * (FWHM_sup*FWHM_inf)/(FWHM_sup+FWHM_inf)? ver nota

    /** ROI com metadados para publicação e depuração. */
    public static class MrRoi {
        public final Roi roi;
        public final String name;
        public final int slice;
        public final String test;
        public MrRoi(Roi roi, String name, int slice, String test) {
            this.roi = roi == null ? null : (Roi) roi.clone();
            this.name = name; this.slice = slice; this.test = test;
            if (this.roi != null) { this.roi.setName(name); this.roi.setPosition(slice); }
        }
    }

    /** Resultado de uma análise de um conjunto (um TE, ou a série toda). */
    public static class MrResult {
        public boolean found = false;
        public String message = "";
        public String label = "";          // ex.: "TE 20"
        public int numSlices = 0;

        // Espessura de corte (fatia 1)
        public double fwhmSupMm = Double.NaN;
        public double fwhmInfMm = Double.NaN;
        public double maxSup = Double.NaN;
        public double maxInf = Double.NaN;
        public double sliceThicknessMm = Double.NaN;  // método ACR

        public double rotationDeg = Double.NaN;        // rotação aplicada à cópia
        public List<MrRoi> rois = new ArrayList<>();
    }

    // ------------------------------------------------------------------
    // Carregamento
    // ------------------------------------------------------------------

    static class Loaded {
        ImageStack stack;      // cópia de processamento (pode ser rotacionada)
        Calibration cal;
        double px, py;
    }

    private static Loaded load(SeriesData sd) {
        Loaded ls = new Loaded();
        ImageStack stack = new ImageStack();
        Calibration cal = null;
        for (File f : sd.getFiles()) {
            ImagePlus imp = new ImagePlus(f.getAbsolutePath());
            if (imp.getWidth() == 0) continue;
            if (cal == null) cal = imp.getCalibration();
            stack.addSlice(imp.getProcessor().duplicate());
        }
        ls.stack = stack;
        ls.cal = cal;
        ls.px = (cal != null && cal.pixelWidth > 0) ? cal.pixelWidth : 1.0;
        ls.py = (cal != null && cal.pixelHeight > 0) ? cal.pixelHeight : 1.0;
        return ls;
    }

    /** Extrai um substack pegando uma fatia a cada 2, a partir de startIndex (1-based). */
    private static Loaded everyOther(Loaded full, int startIndex) {
        Loaded ls = new Loaded();
        ls.cal = full.cal; ls.px = full.px; ls.py = full.py;
        ls.stack = new ImageStack(full.stack.getWidth(), full.stack.getHeight());
        for (int z = startIndex; z <= full.stack.getSize(); z += 2) {
            ls.stack.addSlice(full.stack.getProcessor(z).duplicate());
        }
        return ls;
    }

    // ------------------------------------------------------------------
    // Análise de alto nível (separa TEs quando necessário)
    // ------------------------------------------------------------------

    /**
     * Analisa a série. Quando há 22 fatias (dois ecos intercalados), separa em
     * TE curto (fatias ímpares) e TE longo (pares) e devolve dois resultados.
     */
    public static List<MrResult> analyze(SeriesData sd) {
        List<MrResult> out = new ArrayList<>();
        if (sd == null || sd.getFiles().isEmpty()) {
            MrResult r = new MrResult(); r.message = "Nenhuma série ativa."; out.add(r); return out;
        }
        Loaded full = load(sd);
        if (full.stack.getSize() == 0) {
            MrResult r = new MrResult(); r.message = "Não foi possível carregar a série."; out.add(r); return out;
        }
        if (full.stack.getSize() == 22) {
            out.add(analyzeSet(everyOther(full, 1), "TE curto"));
            out.add(analyzeSet(everyOther(full, 2), "TE longo"));
        } else {
            out.add(analyzeSet(full, ""));
        }
        return out;
    }

    private static MrResult analyzeSet(Loaded ls, String label) {
        MrResult r = new MrResult();
        r.label = label;
        r.numSlices = ls.stack.getSize();

        PhantomGeom g = detectPhantom(ls, 1);
        if (!g.ok) { r.message = "Phantom não localizado na fatia 1."; return r; }
        r.rotationDeg = g.rotationDeg;

        // Corrige a rotação na cópia de processamento (todas as fatias).
        if (Math.abs(g.rotationDeg) > 0.01) {
            for (int z = 1; z <= ls.stack.getSize(); z++) {
                ls.stack.getProcessor(z).setInterpolationMethod(ImageProcessor.BILINEAR);
                ls.stack.getProcessor(z).rotate(g.rotationDeg);
            }
            // Recalcula a geometria na imagem já alinhada.
            g = detectPhantom(ls, 1);
            if (!g.ok) { r.message = "Falha ao realinhar o phantom."; return r; }
            r.rotationDeg = g.rotationDeg; // ~0 agora
        }

        measureSliceThickness(ls, g, r);
        r.found = true;
        return r;
    }

    // ------------------------------------------------------------------
    // Detecção do phantom (contorno, centro, bounding box, orientação)
    // ------------------------------------------------------------------

    static class PhantomGeom {
        boolean ok;
        double bxPx, byPx, wPx, hPx;   // bounding box em pixels
        double cxPx, cyPx;             // centro
        double rotationDeg;            // rotação para alinhar (graus)
    }

    /**
     * Segmenta o phantom por limiar de Otsu e mede bounding box, centro e
     * ângulo da elipse ajustada (orientação), reproduzindo o espírito da macro
     * (doWand a partir do centro), mas de forma determinística.
     */
    private static PhantomGeom detectPhantom(Loaded ls, int slice) {
        PhantomGeom g = new PhantomGeom();
        ImageProcessor ip = ls.stack.getProcessor(slice).duplicate();
        int w = ip.getWidth(), h = ip.getHeight();

        int thr = otsuThreshold(ip);
        // Máscara do phantom (objeto claro sobre fundo escuro).
        boolean[] mask = new boolean[w * h];
        for (int i = 0; i < w * h; i++) mask[i] = (ip.getf(i % w, i / w) >= thr);

        // Momentos da maior componente (aproximada pela máscara inteira do objeto
        // central): centro e matriz de covariância -> ângulo de orientação.
        double sx = 0, sy = 0; long n = 0;
        double minx = w, miny = h, maxx = 0, maxy = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                sx += x; sy += y; n++;
                if (x < minx) minx = x; if (x > maxx) maxx = x;
                if (y < miny) miny = y; if (y > maxy) maxy = y;
            }
        }
        if (n < 50) { g.ok = false; return g; }
        double cx = sx / n, cy = sy / n;
        double cxx = 0, cyy = 0, cxy = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                double dx = x - cx, dy = y - cy;
                cxx += dx * dx; cyy += dy * dy; cxy += dx * dy;
            }
        }
        cxx /= n; cyy /= n; cxy /= n;
        // Ângulo do eixo principal (orientação), em graus.
        double theta = 0.5 * Math.atan2(2 * cxy, cxx - cyy);
        double deg = Math.toDegrees(theta);
        // Normaliza para [-45, 45]: queremos corrigir só pequenas rotações.
        while (deg > 45) deg -= 90;
        while (deg < -45) deg += 90;

        g.ok = true;
        g.bxPx = minx; g.byPx = miny; g.wPx = maxx - minx; g.hPx = maxy - miny;
        g.cxPx = cx; g.cyPx = cy;
        g.rotationDeg = deg;
        return g;
    }

    // ------------------------------------------------------------------
    // Espessura de corte (fatia 1): duas rampas, FWHM subpixel
    // ------------------------------------------------------------------

    /**
     * Detecta as duas rampas de espessura de corte dentro da bounding box do
     * phantom (rampa superior e inferior), extrai o perfil horizontal médio de
     * cada uma e calcula a FWHM com interpolação subpixel. A espessura de corte
     * ACR usa as FWHMs das duas rampas.
     */
    private static void measureSliceThickness(Loaded ls, PhantomGeom g, MrResult r) {
        ImageProcessor ip = ls.stack.getProcessor(1);
        double py = ls.py, px = ls.px;

        // Região das rampas: faixa central horizontal do phantom. Procura as duas
        // linhas de maior intensidade média (as rampas) pela projeção vertical.
        int x0 = (int) Math.round(g.bxPx + 0.08 * g.wPx);
        int x1 = (int) Math.round(g.bxPx + 0.92 * g.wPx);
        int bandTop = (int) Math.round(g.cyPx - 0.30 * g.hPx);
        int bandBot = (int) Math.round(g.cyPx + 0.30 * g.hPx);
        x0 = Math.max(0, x0); x1 = Math.min(ip.getWidth() - 1, x1);
        bandTop = Math.max(0, bandTop); bandBot = Math.min(ip.getHeight() - 1, bandBot);

        // Projeção horizontal (média por linha) na faixa central.
        int rows = bandBot - bandTop + 1;
        double[] rowMean = new double[rows];
        for (int yy = 0; yy < rows; yy++) {
            double s = 0; int c = 0;
            for (int x = x0; x <= x1; x++) { s += ip.getf(x, bandTop + yy); c++; }
            rowMean[yy] = c > 0 ? s / c : 0;
        }
        // As rampas aparecem como dois picos de linha separados verticalmente.
        int[] peaks = twoSeparatedPeaks(rowMean, (int) Math.round(0.08 * g.hPx));
        int ySup = bandTop + peaks[0];
        int yInf = bandTop + peaks[1];

        // Altura de amostragem de cada rampa (adaptativa): ~1/14 da altura, mín 3 px.
        int halfBand = Math.max(2, (int) Math.round(0.035 * g.hPx));

        double[] profSup = horizontalProfile(ip, x0, x1, ySup, halfBand);
        double[] profInf = horizontalProfile(ip, x0, x1, yInf, halfBand);

        double hmSup = maxOf(profSup) / 2.0;
        double hmInf = maxOf(profInf) / 2.0;
        r.maxSup = maxOf(profSup);
        r.maxInf = maxOf(profInf);
        r.fwhmSupMm = fwhmSubpixel(profSup, hmSup) * px;
        r.fwhmInfMm = fwhmSubpixel(profInf, hmInf) * px;

        // Espessura de corte ACR: 0.2 * (fwhmSup*fwhmInf)/(fwhmSup+fwhmInf) * fator
        // de geometria das rampas (tan do ângulo das rampas = 1/10 no ACR -> 0.2).
        if (!Double.isNaN(r.fwhmSupMm) && !Double.isNaN(r.fwhmInfMm)
                && (r.fwhmSupMm + r.fwhmInfMm) > 0) {
            r.sliceThicknessMm = 0.2 * (r.fwhmSupMm * r.fwhmInfMm) / (r.fwhmSupMm + r.fwhmInfMm);
        }

        // ROIs para o ROI Manager (depuração/visualização).
        r.rois.add(new MrRoi(new Roi(x0, ySup - halfBand, x1 - x0, 2 * halfBand),
                "Espessura | Rampa superior", 1, "Espessura"));
        r.rois.add(new MrRoi(new Roi(x0, yInf - halfBand, x1 - x0, 2 * halfBand),
                "Espessura | Rampa inferior", 1, "Espessura"));
    }

    /** Perfil horizontal médio entre yc-halfBand e yc+halfBand. */
    private static double[] horizontalProfile(ImageProcessor ip, int x0, int x1, int yc, int halfBand) {
        int len = x1 - x0 + 1;
        double[] prof = new double[len];
        int yTop = Math.max(0, yc - halfBand), yBot = Math.min(ip.getHeight() - 1, yc + halfBand);
        for (int i = 0; i < len; i++) {
            double s = 0; int c = 0;
            for (int y = yTop; y <= yBot; y++) { s += ip.getf(x0 + i, y); c++; }
            prof[i] = c > 0 ? s / c : 0;
        }
        return prof;
    }

    /** Encontra dois picos de linha separados por pelo menos minSep amostras. */
    private static int[] twoSeparatedPeaks(double[] v, int minSep) {
        int p1 = 0; double m1 = -1;
        for (int i = 0; i < v.length; i++) if (v[i] > m1) { m1 = v[i]; p1 = i; }
        int p2 = -1; double m2 = -1;
        for (int i = 0; i < v.length; i++) {
            if (Math.abs(i - p1) < minSep) continue;
            if (v[i] > m2) { m2 = v[i]; p2 = i; }
        }
        if (p2 < 0) p2 = p1;
        int sup = Math.min(p1, p2), inf = Math.max(p1, p2);
        return new int[]{sup, inf};
    }

    private static double maxOf(double[] v) {
        double m = -Double.MAX_VALUE;
        for (double x : v) if (x > m) m = x;
        return m;
    }

    /** FWHM (em amostras) por cruzamento subpixel do nível de meia-altura. */
    private static double fwhmSubpixel(double[] prof, double halfMax) {
        int n = prof.length;
        double left = Double.NaN, right = Double.NaN;
        for (int i = 0; i < n - 1; i++) {
            if (prof[i] <= halfMax && prof[i + 1] >= halfMax) {
                left = i + (halfMax - prof[i]) / (prof[i + 1] - prof[i]);
                break;
            }
        }
        for (int i = n - 1; i > 0; i--) {
            if (prof[i] <= halfMax && prof[i - 1] >= halfMax) {
                right = i - (halfMax - prof[i]) / (prof[i - 1] - prof[i]);
                break;
            }
        }
        if (Double.isNaN(left) || Double.isNaN(right) || right <= left) return Double.NaN;
        return right - left;
    }

    // ------------------------------------------------------------------
    // Limiar de Otsu (sobre o histograma do processor)
    // ------------------------------------------------------------------

    private static int otsuThreshold(ImageProcessor ip) {
        ImageProcessor b = ip.convertToByte(true);
        int[] hist = b.getHistogram();
        int t = new AutoThresholder().getThreshold(AutoThresholder.Method.Otsu, hist);
        // Converte o limiar (0..255) de volta à escala do processor.
        ImageStatistics st = ImageStatistics.getStatistics(ip, ImageStatistics.MIN_MAX, null);
        double min = st.min, max = st.max;
        return (int) Math.round(min + (max - min) * (t / 255.0));
    }

    /** Linha de depuração (não usada na medição; útil para overlays futuros). */
    static Line debugLine(double x0, double y0, double x1, double y1) {
        return new Line(x0, y0, x1, y1);
    }
}
