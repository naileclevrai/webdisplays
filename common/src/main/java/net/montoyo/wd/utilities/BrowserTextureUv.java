package net.montoyo.wd.utilities;

/**
 * Corrige l'orientation horizontale des textures navigateur.
 * <p>
 * L'axe local +X du mesh suit {@code BlockSide.right}. Sur une face vue de face,
 * cet axe pointe vers la gauche du spectateur — sans correction le contenu
 * (et donc le texte) apparaît en miroir.
 */
public final class BrowserTextureUv {
	private BrowserTextureUv() {
	}

	/** Fraction canvas X → U OpenGL (miroir horizontal pour l'orientation spectateur). */
	public static float mapU(float canvasX01) {
		return 1.0f - canvasX01;
	}

	/**
	 * UV horizontaux d'une cellule mesh : sommet local-x bas ({@code outU01[0]}) et haut ({@code outU01[1]}).
	 * {@code x0}/{@code x1} sont les bords canvas en [0,1] (x0 &lt; x1).
	 */
	public static void mapCellU(float x0, float x1, float[] outU01) {
		outU01[0] = mapU(x0);
		outU01[1] = mapU(x1);
	}
}
