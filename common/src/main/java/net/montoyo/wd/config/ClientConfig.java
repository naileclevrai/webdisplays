package net.montoyo.wd.config;

import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.montoyo.wd.WebDisplays;
import net.montoyo.wd.config.annoconfg.AnnoCFG;
import net.montoyo.wd.config.annoconfg.annotation.format.*;
import net.montoyo.wd.config.annoconfg.annotation.value.Default;
import net.montoyo.wd.config.annoconfg.annotation.value.DoubleRange;
import net.montoyo.wd.config.annoconfg.annotation.value.IntRange;

@Config(type = ModConfig.Type.CLIENT)
public class ClientConfig {
	@SuppressWarnings("unused")
	private static final AnnoCFG CFG = new AnnoCFG(FMLJavaModLoadingContext.get().getModEventBus(), ClientConfig.class);
	public static void init() {
		// loads the class
	}
	
	@Name("load_distance")
	@Comment("How far (in blocks) you can be before a screen starts rendering")
	@Translation("config.webdisplays.load_distance")
	@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
	@Default(valueD = 64)
	public static double loadDistance = 64.0;

	@Name("unload_distance")
	@Comment("How far you can be before a screen stops rendering")
	@Translation("config.webdisplays.unload_distance")
	@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
	@Default(valueD = 96)
	public static double unloadDistance = 96.0;
	
	@Name("pad_resolution")
	@Comment({
			"The resolution that minePads should use",
			"Smaller values produce lower qualities, higher values produce higher qualities",
			"Due to how web browsers work however, the larger this value is, the smaller text is",
			"Also, higher values will invariably lag more",
			"A good goto value for this would be the height of your monitor, in pixels",
			"A standard monitor is (at least currently) 1080",
	})
	@Translation("config.webdisplays.pad_res")
	@IntRange(minV = 0, maxV = Integer.MAX_VALUE)
	@Default(valueI = 720)
	public static int padResolution = 720;

	@Name("screen_quality")
	@Comment({
			"Scale in-world screen resolution (percent).",
			"100 = full resolution, 50 = half, 25 = quarter.",
			"Lower values improve performance at the cost of sharpness.",
	})
	@Translation("config.webdisplays.screen_quality")
	@IntRange(minV = 1, maxV = 100)
	@Default(valueI = 100)
	public static int screenQuality = 100;

	@Skip
	@Default(valueD = 1.0)
	public static double screenQualityScale = 1.0;
	
	@Name("side_pad")
	@Comment({
			"When this is true, the minePad is placed off to the side of the screen when held, so it's visible but doesn't take up too much of the screen",
			"When this is false, the minePad is placed closer to the center of the screen, allow it to be seen better, but taking up more of your view",
	})
	@Translation("config.webdisplays.side_pad")
	@Default(valueBoolean = true)
	public static boolean sidePad = true;

	@Comment({
			"Options relating to input handling"
	})
	@CFGSegment("input")
	public static class Input {
		@Name("keyboard_camera")
		@Comment({
				"If this is on, then the camera will try to focus on the selected element while a keyboard is in use",
				"Elsewise, it'll try to focus on the center of the screen",
		})
		@Translation("config.webdisplays.keyboard_camera")
		@Default(valueBoolean = true)
		public static boolean keyboardCamera = true;

		@Name("switch_buttons")
		@Comment("If the left and right buttons should be swapped when using a laser")
		@Translation("config.webdisplays.switch_buttons")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 30)
		public static boolean switchButtons = true;
	}

	@Comment({
			"AutoVolume makes audio fade off based on distance"
	})
	@CFGSegment("auto_volume")
	public static class AutoVolumeControl {
		@Name("enabled")
		@Comment("Whether or not auto volume should be enabled by default for new screens")
		@Translation("config.webdisplays.auto_vol")
		@Default(valueBoolean = true)
		public static boolean enableAutoVolume = true;

		@Name("default_volume")
		@Comment("Default volume for screens (0-100)")
		@Translation("config.webdisplays.default_vol")
		@DoubleRange(minV = 0, maxV = 100)
		@Default(valueD = 100)
		public static double defaultVolume = 100.0;

		@Name("max_distance")
		@Comment("Distance after which you can't hear anything (in blocks)")
		@Translation("config.webdisplays.max_distance")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 30)
		public static double maxDistance = 30.0;

		@Name("min_distance")
		@Comment("Distance before which the sound is at full volume (in blocks)")
		@Translation("config.webdisplays.min_distance")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 10)
		public static double minDistance = 10.0;
	}

	@CFGSegment("screen_offset")
	public static class ScreenOffset {
		@Name("distance")
		@Comment("Distance (in blocks) beyond which the screen texture is nudged forward")
		@Translation("config.webdisplays.screen_offset.distance")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 64)
		public static double distance = 64.0;

		@Name("pixels")
		@Comment("Forward offset in pixels (1 pixel = 1/16 block). 0 disables the offset")
		@Translation("config.webdisplays.screen_offset.pixels")
		@DoubleRange(minV = 0, maxV = 64)
		@Default(valueD = 2)
		public static double pixels = 2.0;
	}

	@Comment({
			"Distance-based browser resolution scaling (render only, stored resolution unchanged)"
	})
	@CFGSegment("screen_lod")
	public static class ScreenLod {
		@Name("enabled")
		@Comment("Reduce browser resolution when far from the camera")
		@Default(valueBoolean = true)
		public static boolean enabled = true;

		@Name("medium_distance")
		@Comment("Blocks beyond which quality drops to medium_scale")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 48)
		public static double mediumDistance = 48.0;

		@Name("far_distance")
		@Comment("Blocks beyond which quality drops to far_scale")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 96)
		public static double farDistance = 96.0;

		@Name("medium_scale")
		@Comment("Quality multiplier between medium and far distance (0-1)")
		@DoubleRange(minV = 0.05, maxV = 1)
		@Default(valueD = 0.5)
		public static double mediumScale = 0.5;

		@Name("far_scale")
		@Comment("Quality multiplier beyond far_distance (0-1)")
		@DoubleRange(minV = 0.05, maxV = 1)
		@Default(valueD = 0.25)
		public static double farScale = 0.25;
	}

	@Comment({
			"Ambient light extracted from screen color"
	})
	@CFGSegment("ambilight")
	public static class Ambilight {
		@Name("enabled")
		@Comment("Enable ambilight based on the average screen color")
		@Translation("config.webdisplays.ambilight.enabled")
		@Default(valueBoolean = false)
		public static boolean enabled = false;

		@Name("interval_ms")
		@Comment("Sampling interval in milliseconds")
		@Translation("config.webdisplays.ambilight.interval_ms")
		@IntRange(minV = 1, maxV = Integer.MAX_VALUE)
		@Default(valueI = 50)
		public static int intervalMs = 50;

		@Name("smooth_ms")
		@Comment("Transition time between ambilight colors in milliseconds (0 = instant)")
		@Translation("config.webdisplays.ambilight.smooth_ms")
		@IntRange(minV = 0, maxV = Integer.MAX_VALUE)
		@Default(valueI = 0)
		public static int smoothMs = 0;

		@Name("sources_per_edge")
		@Comment("Number of light samples per screen edge (1 = 1, 2 = 4, 3 = 8)")
		@Translation("config.webdisplays.ambilight.sources_per_edge")
		@IntRange(minV = 1, maxV = Integer.MAX_VALUE)
		@Default(valueI = 1)
		public static int sourcesPerEdge = 1;

		@Name("radius")
		@Comment("Light radius multiplier (screen size * multiplier)")
		@Translation("config.webdisplays.ambilight.radius")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 6)
		public static double radius = 6.0;

		@Name("offset")
		@Comment("Forward offset from the screen surface in blocks")
		@Translation("config.webdisplays.ambilight.offset")
		@DoubleRange(minV = 0, maxV = Double.MAX_VALUE)
		@Default(valueD = 0.52)
		public static double offset = 0.52;
	}

	@SuppressWarnings("unused")
	public static void postLoad() {
		if (unloadDistance < loadDistance + 2.0)
			unloadDistance = loadDistance + 2.0;

		if (AutoVolumeControl.maxDistance < AutoVolumeControl.minDistance + 0.1)
			AutoVolumeControl.maxDistance = AutoVolumeControl.minDistance + 0.1;

		if (ScreenOffset.distance < 0)
			ScreenOffset.distance = 0;
		if (ScreenOffset.pixels < 0)
			ScreenOffset.pixels = 0;
		if (ScreenLod.mediumDistance < 0)
			ScreenLod.mediumDistance = 0;
		if (ScreenLod.farDistance < ScreenLod.mediumDistance + 1)
			ScreenLod.farDistance = ScreenLod.mediumDistance + 1;
		if (ScreenLod.mediumScale < 0.05)
			ScreenLod.mediumScale = 0.05;
		if (ScreenLod.mediumScale > 1)
			ScreenLod.mediumScale = 1;
		if (ScreenLod.farScale < 0.05)
			ScreenLod.farScale = 0.05;
		if (ScreenLod.farScale > ScreenLod.mediumScale)
			ScreenLod.farScale = ScreenLod.mediumScale;
		if (Ambilight.intervalMs < 1)
			Ambilight.intervalMs = 1;
		if (Ambilight.smoothMs < 0)
			Ambilight.smoothMs = 0;
		if (Ambilight.sourcesPerEdge < 1)
			Ambilight.sourcesPerEdge = 1;
		if (Ambilight.radius < 0)
			Ambilight.radius = 0;
		if (Ambilight.offset < 0)
			Ambilight.offset = 0;
		if (screenQuality < 1)
			screenQuality = 1;
		if (screenQuality > 100)
			screenQuality = 100;

		// cache pad resolution
		WebDisplays.INSTANCE.padResY = padResolution;
		WebDisplays.INSTANCE.padResX = WebDisplays.INSTANCE.padResY * WebDisplays.PAD_RATIO;

		// cache unload/load distances
		WebDisplays.INSTANCE.unloadDistance2 = unloadDistance * unloadDistance;
		WebDisplays.INSTANCE.loadDistance2 = loadDistance * loadDistance;

		// cache audio distances
		WebDisplays.INSTANCE.avDist100 = (float) AutoVolumeControl.minDistance;
		WebDisplays.INSTANCE.avDist0 = (float) AutoVolumeControl.maxDistance;

		screenQualityScale = screenQuality / 100.0;
		if (WebDisplays.PROXY != null)
			WebDisplays.PROXY.onScreenQualityChanged();

		// Debug: Print configuration values
		System.out.println("[WebDisplays] Configuration loaded:");
		System.out.println("[WebDisplays]   loadDistance = " + loadDistance + " blocks");
		System.out.println("[WebDisplays]   unloadDistance = " + unloadDistance + " blocks");
		System.out.println("[WebDisplays]   Effective render distance = " + Math.sqrt(loadDistance * loadDistance * 16) + " blocks");
	}
}
