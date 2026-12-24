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
        // Garante a ordem anatômica (Instance Number), não a ordem alfabética
        // dos nomes de arquivo (I10, I100, I110, I20...). Reproduz o que a árvore
        // de séries faz ao montar o stack.
        List<File> files = new ArrayList<>(sd.getFiles());
        files.sort((a, b) -> Integer.compare(
                instanceNumber(sd.getMetadata(a)), instanceNumber(sd.getMetadata(b))));
        for (File f : files) {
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

    private static int instanceNumber(String meta) {
        String s = DicomProcessor.getTag(meta, "0020,0013");
        if (s == null || s.trim().isEmpty()) return Integer.MAX_VALUE;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return Integer.MAX_VALUE; }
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
        // O phantom ACR de RM é cilíndrico (seção circular): os momentos de 2ª
        // ordem da máscara do disco são quase isotrópicos e dão um ângulo de
        // orientação instável/sem sentido. Por isso NÃO estimamos rotação a
        // partir do disco. A rotação do phantom é tratada localmente em cada
        // teste (barras/rampas acompanham pequenas inclinações). Mantém 0 aqui.
        double deg = 0.0;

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
        double px = ls.px;

        // As duas rampas de espessura ficam dentro do "slot" escuro horizontal
        // próximo ao centro do phantom (banda longa e escura). Detecta esse slot
        // e mede a FWHM de cada rampa contra o piso (fundo) do slot.
        int[] slot = findDarkSlot(ip, g);     // {xa, xb, yTop, yBot}
        if (slot == null) { r.message = "Slot de espessura não localizado."; return; }
        int xa = slot[0], xb = slot[1], yTop = slot[2], yBot = slot[3];
        int yMid = (yTop + yBot) / 2;

        // Recorta margens laterais (bordas do slot encostam no corpo do phantom).
        int inset = Math.max(2, (int) Math.round(3.0 / px));
        int sxa = xa + inset, sxb = xb - inset;

        double[] profSup = bandColumnProfile(ip, sxa, sxb, yTop + 1, Math.max(2, yMid - yTop - 1));
        double[] profInf = bandColumnProfile(ip, sxa, sxb, yMid + 1, Math.max(2, yBot - yMid - 1));

        r.maxSup = maxOf(profSup);
        r.maxInf = maxOf(profInf);
        // Meia-altura relativa ao piso do slot (contraste baixo): floor + (max-floor)/2.
        r.fwhmSupMm = fwhmAboveFloor(profSup) * px;
        r.fwhmInfMm = fwhmAboveFloor(profInf) * px;

        // Espessura de corte ACR: 0.2 * (fwhmSup*fwhmInf)/(fwhmSup+fwhmInf).
        if (!Double.isNaN(r.fwhmSupMm) && !Double.isNaN(r.fwhmInfMm)
                && (r.fwhmSupMm + r.fwhmInfMm) > 0) {
            r.sliceThicknessMm = 0.2 * (r.fwhmSupMm * r.fwhmInfMm) / (r.fwhmSupMm + r.fwhmInfMm);
        }

        r.rois.add(new MrRoi(new Roi(sxa, yTop + 1, sxb - sxa, Math.max(2, yMid - yTop - 1)),
                "Espessura | Rampa superior", 1, "Espessura"));
        r.rois.add(new MrRoi(new Roi(sxa, yMid + 1, sxb - sxa, Math.max(2, yBot - yMid - 1)),
                "Espessura | Rampa inferior", 1, "Espessura"));
    }

    /**
     * Localiza o slot escuro horizontal (onde ficam as rampas de espessura).
     * Para cada linha dentro do corpo do phantom, conta pixels abaixo do limiar
     * de Otsu na largura central; o slot é a banda contígua de linhas com muitos
     * pixels escuros mais próxima do centro vertical do phantom. Retorna
     * {xa, xb, yTop, yBot} ou null.
     */
    private static int[] findDarkSlot(ImageProcessor ip, PhantomGeom g) {
        int thr = otsuThreshold(ip);
        int xa = (int) Math.round(g.bxPx + 0.10 * g.wPx);
        int xb = (int) Math.round(g.bxPx + 0.90 * g.wPx);
        int ya = (int) Math.round(g.byPx + 0.20 * g.hPx);
        int yb = (int) Math.round(g.byPx + 0.80 * g.hPx);
        xa = Math.max(0, xa); xb = Math.min(ip.getWidth() - 1, xb);
        ya = Math.max(0, ya); yb = Math.min(ip.getHeight() - 1, yb);
        int width = xb - xa + 1;

        boolean[] darkRow = new boolean[yb - ya + 1];
        for (int y = ya; y <= yb; y++) {
            int dark = 0;
            for (int x = xa; x <= xb; x++) if (ip.getf(x, y) < thr) dark++;
            darkRow[y - ya] = dark > 0.5 * width;   // maioria da linha escura
        }
        // Banda contígua de linhas escuras mais próxima do centro vertical.
        int cyRel = (int) Math.round(g.cyPx - ya);
        int best0 = -1, best1 = -1, bestDist = Integer.MAX_VALUE;
        int i = 0;
        while (i < darkRow.length) {
            if (!darkRow[i]) { i++; continue; }
            int j = i;
            while (j + 1 < darkRow.length && darkRow[j + 1]) j++;
            int mid = (i + j) / 2;
            int dist = Math.abs(mid - cyRel);
            if ((j - i) >= 2 && dist < bestDist) { bestDist = dist; best0 = i; best1 = j; }
            i = j + 1;
        }
        if (best0 < 0) return null;
        return new int[]{xa, xb, ya + best0, ya + best1};
    }

    /**
     * FWHM (em amostras) de um perfil de baixo contraste: meia-altura definida
     * como floor + (max - floor)/2, onde floor é a mediana dos 20% menores
     * valores (piso do slot). Retorna NaN se não bracketar.
     */
    private static double fwhmAboveFloor(double[] prof) {
        if (prof == null || prof.length < 4) return Double.NaN;
        double[] sorted = prof.clone();
        java.util.Arrays.sort(sorted);
        int k = Math.max(1, sorted.length / 5);
        double floor = 0; for (int i = 0; i < k; i++) floor += sorted[i];
        floor /= k;
        double max = sorted[sorted.length - 1];
        if (max - floor < 1e-6) return Double.NaN;
        double half = floor + (max - floor) / 2.0;
        return fwhmSubpixel(prof, half);
    }

    /**
     * Perfil horizontal igual ao getProfile() de um retângulo no ImageJ: para
     * cada coluna x em [xa,xb], a média das linhas y em [yTop, yTop+height).
     */
    private static double[] bandColumnProfile(ImageProcessor ip, int xa, int xb, int yTop, int height) {
        xa = Math.max(0, xa); xb = Math.min(ip.getWidth() - 1, xb);
        yTop = Math.max(0, yTop);
        int yBot = Math.min(ip.getHeight() - 1, yTop + height - 1);
        int len = xb - xa + 1;
        double[] prof = new double[len];
        for (int i = 0; i < len; i++) {
            double s = 0; int c = 0;
            for (int y = yTop; y <= yBot; y++) { s += ip.getf(xa + i, y); c++; }
            prof[i] = c > 0 ? s / c : 0;
        }
        return prof;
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
