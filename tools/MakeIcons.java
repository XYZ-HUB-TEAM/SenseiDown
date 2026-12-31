import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public class MakeIcons {
    static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        while (cur.getWidth() / 2 >= w && cur.getHeight() / 2 >= h) {
            int nw = Math.max(w, cur.getWidth() / 2);
            int nh = Math.max(h, cur.getHeight() / 2);
            BufferedImage tmp = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = tmp.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(cur, 0, 0, nw, nh, null);
            g.dispose();
            cur = tmp;
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(cur, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    static BufferedImage makeRounded(BufferedImage sq, int radiusPx) {
        int s = sq.getWidth();
        BufferedImage out = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setClip(new RoundRectangle2D.Float(0, 0, s, s, radiusPx, radiusPx));
        g.drawImage(sq, 0, 0, null);
        g.setClip(null);
        // Subtle metallic hairline rim on in-app mark
        g.setStroke(new BasicStroke(Math.max(1.5f, s * 0.012f)));
        g.setColor(new Color(255, 255, 255, 36));
        float ins = Math.max(0.75f, s * 0.006f);
        g.draw(new RoundRectangle2D.Float(ins, ins, s - ins * 2, s - ins * 2, radiusPx, radiusPx));
        g.dispose();
        return out;
    }

    static BufferedImage makeCircle(BufferedImage sq) {
        int s = sq.getWidth();
        BufferedImage out = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setClip(new Ellipse2D.Float(0, 0, s, s));
        g.drawImage(sq, 0, 0, null);
        g.dispose();
        return out;
    }

    static BufferedImage makeAdaptiveFg(BufferedImage src, int canvasSize, double contentScale, Color bgColor) {
        BufferedImage out = new BufferedImage(canvasSize, canvasSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // Fill edge-matched dark matte color seamlessly behind scaled icon
        g.setColor(bgColor);
        g.fillRect(0, 0, canvasSize, canvasSize);
        int inner = (int) Math.round(canvasSize * contentScale);
        int off = (canvasSize - inner) / 2;
        BufferedImage scaled = resize(src, inner, inner);
        g.drawImage(scaled, off, off, null);
        g.dispose();
        return out;
    }

    public static void main(String[] args) throws Exception {
        BufferedImage src = ImageIO.read(new File(args[0]));
        File res = new File(args[1]);
        int cornerRgb = src.getRGB(4, 4);
        Color cornerColor = new Color(cornerRgb);
        System.out.printf("Source: %dx%d corner=#%02X%02X%02X%n",
                src.getWidth(), src.getHeight(), cornerColor.getRed(), cornerColor.getGreen(), cornerColor.getBlue());

        // Tightly center-crop slight outer padding? No, source already looks super balanced!
        // In-app brand mark (256x256 rounded squircle with subtle metallic rim)
        File nodpi = new File(res, "drawable-nodpi");
        nodpi.mkdirs();
        BufferedImage brandSq = resize(src, 256, 256);
        ImageIO.write(makeRounded(brandSq, 62), "png", new File(nodpi, "ic_brand_mark.png"));

        // Adaptive foreground (432x432): scaled to 0.72 inside full 108dp canvas (safe zone is 0.61-0.66)
        // Wait: because the icon itself already has ~20% black margin, scale 0.80 fills launcher beautifully with zero crop!
        BufferedImage fg = makeAdaptiveFg(src, 432, 0.80, cornerColor);
        ImageIO.write(fg, "png", new File(nodpi, "ic_launcher_fg_art.png"));

        // Adaptive background (432x432 solid edge-matched obsidian color)
        BufferedImage bg = new BufferedImage(432, 432, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb = bg.createGraphics();
        gb.setColor(cornerColor);
        gb.fillRect(0, 0, 432, 432);
        gb.dispose();
        ImageIO.write(bg, "png", new File(nodpi, "ic_launcher_bg_art.png"));

        // Legacy mipmap PNGs (all densities)
        String[] dens = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        int[] sizes = {48, 72, 96, 144, 192};
        for (int i = 0; i < dens.length; i++) {
            File dir = new File(res, "mipmap-" + dens[i]);
            dir.mkdirs();
            BufferedImage sq = resize(src, sizes[i], sizes[i]);
            ImageIO.write(makeRounded(sq, Math.round(sizes[i] * 0.22f)), "png", new File(dir, "ic_launcher.png"));
            ImageIO.write(makeCircle(sq), "png", new File(dir, "ic_launcher_round.png"));
        }
        System.out.println("ICONS_GENERATED_OK");
    }
}
