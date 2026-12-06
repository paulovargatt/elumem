// GENERATED from gen-final/geo.py - do not edit by hand; regenerate instead.
package com.paulo.elumem.ui.brand

import androidx.compose.ui.graphics.Color

/**
 * Elumem mark ("Anéis de luz"). Mark units: u = D / 100, origin = top-left of the D x D box, y grows down.
 * Paint order inside a layer = list order. Gradient coordinates are absolute mark units.
 */
object ElumemMarkSpec {
    class Stop(val offset: Float, val color: Color)
    sealed interface Paint
    class Solid(val color: Color) : Paint
    class Linear(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val stops: List<Stop>) : Paint
    class Radial(val cx: Float, val cy: Float, val r: Float, val stops: List<Stop>) : Paint

    sealed interface Shape
    class Circle(val cx: Float, val cy: Float, val r: Float) : Shape
    /** stroke centred on r */
    class Ring(val cx: Float, val cy: Float, val r: Float, val width: Float) : Shape
    /** circle(cx, cy, r) minus the same circle moved by (dx, dy) */
    class Crescent(val cx: Float, val cy: Float, val r: Float, val dx: Float, val dy: Float) : Shape
    /** drawn as a circle of radius rx with scaleY = ry / rx about (cx, cy); the radial paint is given for that circle */
    class Ellipse(val cx: Float, val cy: Float, val rx: Float, val ry: Float) : Shape

    class Prim(val name: String, val shape: Shape, val paint: Paint)
    class Layer(val diameter: Float, val cy: Float, val halo: Float, val prims: List<Prim>)

    val ACCENT = Color(0xFF3D4BF5)
    val INK = Color(0xFF12141C)

    /** Detailed mark, 5 layers: use at D >= 56 dp. Index 0 = outer (oldest), last = core (newest). */
    val DETAILED: List<Layer> = listOf(
        Layer(diameter = 100f, cy = 50f, halo = 0.3f, prims = listOf(
                Prim("shadow0", Circle(50f, 53.4f, 59.1f), Radial(50f, 53.4f, 59.1f, listOf(Stop(0f, Color(0x33181E6E)), Stop(0.7039f, Color(0x32181E6E)), Stop(0.7462f, Color(0x2E181E6E)), Stop(0.7885f, Color(0x25181E6E)), Stop(0.8308f, Color(0x17181E6E)), Stop(0.8731f, Color(0x0A181E6E)), Stop(0.9154f, Color(0x03181E6E)), Stop(0.9577f, Color(0x01181E6E)), Stop(1f, Color(0x00181E6E))))),
                Prim("shadow1", Circle(50f, 51.4f, 52.6f), Radial(50f, 51.4f, 52.6f, listOf(Stop(0f, Color(0x1F181E6E)), Stop(0.9049f, Color(0x1E181E6E)), Stop(0.9185f, Color(0x1C181E6E)), Stop(0.9321f, Color(0x16181E6E)), Stop(0.9457f, Color(0x0E181E6E)), Stop(0.9593f, Color(0x06181E6E)), Stop(0.9728f, Color(0x02181E6E)), Stop(0.9864f, Color(0x00181E6E)), Stop(1f, Color(0x00181E6E))))),
                Prim("wall", Circle(50f, 51.6f, 50f), Linear(50f, 51.6f, 50f, 101.6f, listOf(Stop(0f, Color(0xFFDADEEF)), Stop(1f, Color(0xFFC5CAE3))))),
                Prim("halo", Ring(50f, 50f, 50.15f, 0.3f), Solid(Color(0xE6FFFFFF))),
                Prim("face", Circle(50f, 50f, 50f), Linear(50f, 0f, 50f, 100f, listOf(Stop(0f, Color(0xFFFDFDFF)), Stop(1f, Color(0xFFEFF1FA))))),
                Prim("shade", Circle(50f, 50f, 50f), Linear(50f, 0f, 50f, 100f, listOf(Stop(0.55f, Color(0x003D4BF5)), Stop(1f, Color(0x0D3D4BF5))))),
                Prim("edgeShade", Crescent(50f, 50f, 50f, 0f, -0.3f), Solid(Color(0x0F1A205A))),
                Prim("edgeLight", Crescent(50f, 50f, 50f, 0.16f, 0.44f), Linear(15f, 0f, 95f, 60f, listOf(Stop(0f, Color(0xFFFFFFFF)), Stop(0.55f, Color(0xBFFFFFFF)), Stop(1f, Color(0x26FFFFFF))))))),
        Layer(diameter = 78f, cy = 46f, halo = 0.34f, prims = listOf(
                Prim("shadow0", Circle(50f, 48.4f, 43.1f), Radial(50f, 48.4f, 43.1f, listOf(Stop(0f, Color(0x3D1E26AA)), Stop(0.8028f, Color(0x3C1E26AA)), Stop(0.831f, Color(0x371E26AA)), Stop(0.8591f, Color(0x2C1E26AA)), Stop(0.8873f, Color(0x1B1E26AA)), Stop(0.9155f, Color(0x0C1E26AA)), Stop(0.9437f, Color(0x041E26AA)), Stop(0.9718f, Color(0x011E26AA)), Stop(1f, Color(0x001E26AA))))),
                Prim("wall", Circle(50f, 47.4f, 39f), Linear(50f, 47.4f, 50f, 86.4f, listOf(Stop(0f, Color(0xFFC2C8F6)), Stop(1f, Color(0xFFA9B1F1))))),
                Prim("halo", Ring(50f, 46f, 39.17f, 0.34f), Solid(Color(0xF5FFFFFF))),
                Prim("face", Circle(50f, 46f, 39f), Linear(50f, 7f, 50f, 85f, listOf(Stop(0f, Color(0xFFF1F3FF)), Stop(1f, Color(0xFFDADFFF))))),
                Prim("shade", Circle(50f, 46f, 39f), Linear(50f, 7f, 50f, 85f, listOf(Stop(0.55f, Color(0x003D4BF5)), Stop(1f, Color(0x143D4BF5))))),
                Prim("edgeShade", Crescent(50f, 46f, 39f, 0f, -0.3f), Solid(Color(0x1A3440EB))),
                Prim("edgeLight", Crescent(50f, 46f, 39f, 0.14f, 0.4f), Linear(22.7f, 7f, 85.1f, 53.8f, listOf(Stop(0f, Color(0xFFFFFFFF)), Stop(0.55f, Color(0xBFFFFFFF)), Stop(1f, Color(0x26FFFFFF))))))),
        Layer(diameter = 57f, cy = 42f, halo = 0.34f, prims = listOf(
                Prim("shadow0", Circle(50f, 44f, 31.9f), Radial(50f, 44f, 31.9f, listOf(Stop(0f, Color(0x4C1E26BE)), Stop(0.7806f, Color(0x4B1E26BE)), Stop(0.8119f, Color(0x451E26BE)), Stop(0.8433f, Color(0x371E26BE)), Stop(0.8746f, Color(0x221E26BE)), Stop(0.906f, Color(0x0F1E26BE)), Stop(0.9373f, Color(0x041E26BE)), Stop(0.9687f, Color(0x011E26BE)), Stop(1f, Color(0x001E26BE))))),
                Prim("wall", Circle(50f, 43.3f, 28.5f), Linear(50f, 43.3f, 50f, 71.8f, listOf(Stop(0f, Color(0xFF959FF7)), Stop(1f, Color(0xFF808CF2))))),
                Prim("halo", Ring(50f, 42f, 28.67f, 0.34f), Solid(Color(0xF0FFFFFF))),
                Prim("face", Circle(50f, 42f, 28.5f), Linear(50f, 13.5f, 50f, 70.5f, listOf(Stop(0f, Color(0xFFD8DDFF)), Stop(1f, Color(0xFFB4BCFF))))),
                Prim("shade", Circle(50f, 42f, 28.5f), Linear(50f, 13.5f, 50f, 70.5f, listOf(Stop(0.55f, Color(0x002832DC)), Stop(1f, Color(0x1A2832DC))))),
                Prim("edgeShade", Crescent(50f, 42f, 28.5f, 0f, -0.3f), Solid(Color(0x242832DC))),
                Prim("edgeLight", Crescent(50f, 42f, 28.5f, 0.12f, 0.38f), Linear(30.05f, 13.5f, 75.65f, 47.7f, listOf(Stop(0f, Color(0xF2FFFFFF)), Stop(0.55f, Color(0xB6FFFFFF)), Stop(1f, Color(0x24FFFFFF))))))),
        Layer(diameter = 38f, cy = 38f, halo = 0.34f, prims = listOf(
                Prim("shadow0", Circle(50f, 39.7f, 21.7f), Radial(50f, 39.7f, 21.7f, listOf(Stop(0f, Color(0x611E26D2)), Stop(0.7465f, Color(0x5F1E26D2)), Stop(0.7828f, Color(0x571E26D2)), Stop(0.819f, Color(0x451E26D2)), Stop(0.8552f, Color(0x2B1E26D2)), Stop(0.8914f, Color(0x131E26D2)), Stop(0.9276f, Color(0x061E26D2)), Stop(0.9638f, Color(0x011E26D2)), Stop(1f, Color(0x001E26D2))))),
                Prim("wall", Circle(50f, 39.2f, 19f), Linear(50f, 39.2f, 50f, 58.2f, listOf(Stop(0f, Color(0xFF5F6CF0)), Stop(1f, Color(0xFF4F5BE6))))),
                Prim("halo", Ring(50f, 38f, 19.17f, 0.34f), Solid(Color(0xE6FFFFFF))),
                Prim("face", Circle(50f, 38f, 19f), Linear(50f, 19f, 50f, 57f, listOf(Stop(0f, Color(0xFFACB4FF)), Stop(1f, Color(0xFF8590FC))))),
                Prim("shade", Circle(50f, 38f, 19f), Linear(50f, 19f, 50f, 57f, listOf(Stop(0.55f, Color(0x001E28C8)), Stop(1f, Color(0x1F1E28C8))))),
                Prim("edgeShade", Crescent(50f, 38f, 19f, 0f, -0.3f), Solid(Color(0x2E1E28C8))),
                Prim("edgeLight", Crescent(50f, 38f, 19f, 0.1f, 0.36f), Linear(36.7f, 19f, 67.1f, 41.8f, listOf(Stop(0f, Color(0xD9FFFFFF)), Stop(0.55f, Color(0xA3FFFFFF)), Stop(1f, Color(0x21FFFFFF))))))),
        Layer(diameter = 22f, cy = 34f, halo = 0.32f, prims = listOf(
                Prim("shadow0", Circle(50f, 35.5f, 13.7f), Radial(50f, 35.5f, 13.7f, listOf(Stop(0f, Color(0x8C2D38E6)), Stop(0.635f, Color(0x892D38E6)), Stop(0.6872f, Color(0x7E2D38E6)), Stop(0.7393f, Color(0x642D38E6)), Stop(0.7914f, Color(0x3E2D38E6)), Stop(0.8436f, Color(0x1B2D38E6)), Stop(0.8957f, Color(0x082D38E6)), Stop(0.9479f, Color(0x022D38E6)), Stop(1f, Color(0x002D38E6))))),
                Prim("wall", Circle(50f, 35f, 11f), Linear(50f, 35f, 50f, 46f, listOf(Stop(0f, Color(0xFF2731BC)), Stop(1f, Color(0xFF1C2596))))),
                Prim("halo", Ring(50f, 34f, 11.16f, 0.32f), Solid(Color(0xD9FFFFFF))),
                Prim("face", Circle(50f, 34f, 11f), Radial(47.58f, 30.26f, 15.84f, listOf(Stop(0f, Color(0xFF8E98FF)), Stop(0.3f, Color(0xFF5866FB)), Stop(0.58f, Color(0xFF3D4BF5)), Stop(1f, Color(0xFF2C38D6))))),
                Prim("caustic", Crescent(50f, 34f, 11f, 0f, -6.6f), Radial(50f, 44.34f, 10.12f, listOf(Stop(0f, Color(0xFFB3BBFF)), Stop(0.34f, Color(0x998592FF)), Stop(0.62f, Color(0x006F7CFF)), Stop(1f, Color(0x006F7CFF))))),
                Prim("window", Crescent(50f, 34f, 8.8f, 1.21f, 1.65f), Linear(41.75f, 27.95f, 53.85f, 36.75f, listOf(Stop(0f, Color(0x00FFFFFF)), Stop(0.24f, Color(0xB8FFFFFF)), Stop(0.5f, Color(0x6BFFFFFF)), Stop(0.9f, Color(0x00FFFFFF))))),
                Prim("specular", Circle(46.04f, 29.38f, 3.3f), Radial(46.04f, 29.38f, 3.3f, listOf(Stop(0f, Color(0xF2FFFFFF)), Stop(0.35f, Color(0x99FFFFFF)), Stop(1f, Color(0x00FFFFFF))))),
                Prim("edgeShade", Crescent(50f, 34f, 11f, 0f, -0.3f), Solid(Color(0x4C0E146E))),
                Prim("edgeLight", Crescent(50f, 34f, 11f, 0.1f, 0.34f), Linear(42.3f, 23f, 59.9f, 36.2f, listOf(Stop(0f, Color(0xBFFFFFFF)), Stop(0.55f, Color(0x8FFFFFFF)), Stop(1f, Color(0x1DFFFFFF))))))))

    /** Compact mark, 4 layers: use at D < 56 dp and in the app icon. */
    val COMPACT: List<Layer> = listOf(
        Layer(diameter = 100f, cy = 50f, halo = 0.8f, prims = listOf(
                Prim("shadow0", Circle(50f, 54f, 59.1f), Radial(50f, 54f, 59.1f, listOf(Stop(0f, Color(0x3D181E6E)), Stop(0.7039f, Color(0x3C181E6E)), Stop(0.7462f, Color(0x37181E6E)), Stop(0.7885f, Color(0x2C181E6E)), Stop(0.8308f, Color(0x1B181E6E)), Stop(0.8731f, Color(0x0C181E6E)), Stop(0.9154f, Color(0x04181E6E)), Stop(0.9577f, Color(0x01181E6E)), Stop(1f, Color(0x00181E6E))))),
                Prim("shadow1", Circle(50f, 51.8f, 53.2f), Radial(50f, 51.8f, 53.2f, listOf(Stop(0f, Color(0x24181E6E)), Stop(0.8872f, Color(0x23181E6E)), Stop(0.9033f, Color(0x20181E6E)), Stop(0.9194f, Color(0x1A181E6E)), Stop(0.9356f, Color(0x10181E6E)), Stop(0.9517f, Color(0x07181E6E)), Stop(0.9678f, Color(0x02181E6E)), Stop(0.9839f, Color(0x00181E6E)), Stop(1f, Color(0x00181E6E))))),
                Prim("wall", Circle(50f, 52.4f, 50f), Linear(50f, 52.4f, 50f, 102.4f, listOf(Stop(0f, Color(0xFFD3D8EE)), Stop(1f, Color(0xFFBCC2DE))))),
                Prim("halo", Ring(50f, 50f, 50.4f, 0.8f), Solid(Color(0x1A1A205A))),
                Prim("face", Circle(50f, 50f, 50f), Linear(50f, 0f, 50f, 100f, listOf(Stop(0f, Color(0xFFFBFCFF)), Stop(1f, Color(0xFFECEEFB))))),
                Prim("shade", Circle(50f, 50f, 50f), Linear(50f, 0f, 50f, 100f, listOf(Stop(0.55f, Color(0x003D4BF5)), Stop(1f, Color(0x0F3D4BF5))))),
                Prim("edgeShade", Crescent(50f, 50f, 50f, 0f, -0.45f), Solid(Color(0x141A205A))),
                Prim("edgeLight", Crescent(50f, 50f, 50f, 0.2f, 0.6f), Linear(15f, 0f, 95f, 60f, listOf(Stop(0f, Color(0xFFFFFFFF)), Stop(0.55f, Color(0xBFFFFFFF)), Stop(1f, Color(0x26FFFFFF))))))),
        Layer(diameter = 72f, cy = 45.5f, halo = 0.6f, prims = listOf(
                Prim("shadow0", Circle(50f, 48.1f, 40.1f), Radial(50f, 48.1f, 40.1f, listOf(Stop(0f, Color(0x471E26AA)), Stop(0.788f, Color(0x461E26AA)), Stop(0.8183f, Color(0x401E26AA)), Stop(0.8486f, Color(0x331E26AA)), Stop(0.8789f, Color(0x201E26AA)), Stop(0.9092f, Color(0x0E1E26AA)), Stop(0.9394f, Color(0x041E26AA)), Stop(0.9697f, Color(0x011E26AA)), Stop(1f, Color(0x001E26AA))))),
                Prim("wall", Circle(50f, 47.6f, 36f), Linear(50f, 47.6f, 50f, 83.6f, listOf(Stop(0f, Color(0xFFAEB6F6)), Stop(1f, Color(0xFF98A2F2))))),
                Prim("halo", Ring(50f, 45.5f, 36.3f, 0.6f), Solid(Color(0xF5FFFFFF))),
                Prim("face", Circle(50f, 45.5f, 36f), Linear(50f, 9.5f, 50f, 81.5f, listOf(Stop(0f, Color(0xFFE3E7FF)), Stop(1f, Color(0xFFC6CCFF))))),
                Prim("shade", Circle(50f, 45.5f, 36f), Linear(50f, 9.5f, 50f, 81.5f, listOf(Stop(0.55f, Color(0x003D4BF5)), Stop(1f, Color(0x143D4BF5))))),
                Prim("edgeShade", Crescent(50f, 45.5f, 36f, 0f, -0.45f), Solid(Color(0x1F3440EB))),
                Prim("edgeLight", Crescent(50f, 45.5f, 36f, 0.16f, 0.5f), Linear(24.8f, 9.5f, 82.4f, 52.7f, listOf(Stop(0f, Color(0xFFFFFFFF)), Stop(0.55f, Color(0xBFFFFFFF)), Stop(1f, Color(0x26FFFFFF))))))),
        Layer(diameter = 46f, cy = 41f, halo = 0.55f, prims = listOf(
                Prim("shadow0", Circle(50f, 43.2f, 26.4f), Radial(50f, 43.2f, 26.4f, listOf(Stop(0f, Color(0x611E26BE)), Stop(0.7348f, Color(0x5F1E26BE)), Stop(0.7727f, Color(0x571E26BE)), Stop(0.8106f, Color(0x451E26BE)), Stop(0.8485f, Color(0x2B1E26BE)), Stop(0.8864f, Color(0x131E26BE)), Stop(0.9242f, Color(0x061E26BE)), Stop(0.9621f, Color(0x011E26BE)), Stop(1f, Color(0x001E26BE))))),
                Prim("wall", Circle(50f, 42.9f, 23f), Linear(50f, 42.9f, 50f, 65.9f, listOf(Stop(0f, Color(0xFF5F6CF0)), Stop(1f, Color(0xFF4F5BE6))))),
                Prim("halo", Ring(50f, 41f, 23.275f, 0.55f), Solid(Color(0xEBFFFFFF))),
                Prim("face", Circle(50f, 41f, 23f), Linear(50f, 18f, 50f, 64f, listOf(Stop(0f, Color(0xFFA9B1FF)), Stop(1f, Color(0xFF8590FC))))),
                Prim("shade", Circle(50f, 41f, 23f), Linear(50f, 18f, 50f, 64f, listOf(Stop(0.55f, Color(0x001E28C8)), Stop(1f, Color(0x1F1E28C8))))),
                Prim("edgeShade", Crescent(50f, 41f, 23f, 0f, -0.45f), Solid(Color(0x2E1E28C8))),
                Prim("edgeLight", Crescent(50f, 41f, 23f, 0.14f, 0.46f), Linear(33.9f, 18f, 70.7f, 45.6f, listOf(Stop(0f, Color(0xE0FFFFFF)), Stop(0.55f, Color(0xA8FFFFFF)), Stop(1f, Color(0x22FFFFFF))))))),
        Layer(diameter = 24f, cy = 36.5f, halo = 0.5f, prims = listOf(
                Prim("shadow0", Circle(50f, 38.3f, 14.8f), Radial(50f, 38.3f, 14.8f, listOf(Stop(0f, Color(0x8C2D38E6)), Stop(0.6284f, Color(0x892D38E6)), Stop(0.6815f, Color(0x7E2D38E6)), Stop(0.7346f, Color(0x642D38E6)), Stop(0.7876f, Color(0x3E2D38E6)), Stop(0.8407f, Color(0x1B2D38E6)), Stop(0.8938f, Color(0x082D38E6)), Stop(0.9469f, Color(0x022D38E6)), Stop(1f, Color(0x002D38E6))))),
                Prim("wall", Circle(50f, 38.2f, 12f), Linear(50f, 38.2f, 50f, 50.2f, listOf(Stop(0f, Color(0xFF2731BC)), Stop(1f, Color(0xFF1C2596))))),
                Prim("halo", Ring(50f, 36.5f, 12.25f, 0.5f), Solid(Color(0xE0FFFFFF))),
                Prim("face", Circle(50f, 36.5f, 12f), Radial(47.36f, 32.42f, 17.28f, listOf(Stop(0f, Color(0xFF8E98FF)), Stop(0.3f, Color(0xFF5866FB)), Stop(0.58f, Color(0xFF3D4BF5)), Stop(1f, Color(0xFF2C38D6))))),
                Prim("caustic", Crescent(50f, 36.5f, 12f, 0f, -7.2f), Radial(50f, 47.78f, 11.04f, listOf(Stop(0f, Color(0xFFB3BBFF)), Stop(0.34f, Color(0x998592FF)), Stop(0.62f, Color(0x006F7CFF)), Stop(1f, Color(0x006F7CFF))))),
                Prim("specular", Circle(45.68f, 31.46f, 3.6f), Radial(45.68f, 31.46f, 3.6f, listOf(Stop(0f, Color(0xF2FFFFFF)), Stop(0.35f, Color(0x99FFFFFF)), Stop(1f, Color(0x00FFFFFF))))),
                Prim("edgeShade", Crescent(50f, 36.5f, 12f, 0f, -0.45f), Solid(Color(0x4C0E146E))),
                Prim("edgeLight", Crescent(50f, 36.5f, 12f, 0.12f, 0.44f), Linear(41.6f, 24.5f, 60.8f, 38.9f, listOf(Stop(0f, Color(0xBFFFFFFF)), Stop(0.55f, Color(0x8FFFFFFF)), Stop(1f, Color(0x1DFFFFFF))))))))

    /** Lume bloom: drawn inside the core's transform, immediately BEFORE the core layer's prims. */
    val GLOW_DETAILED = Prim("glow", Circle(50f, 34f, 17.6f), Radial(50f, 34f, 17.6f, listOf(Stop(0f, Color(0x00FFFFFF)), Stop(0.62f, Color(0x8CFFFFFF)), Stop(1f, Color(0x00FFFFFF)))))
    val GLOW_COMPACT = Prim("glow", Circle(50f, 36.5f, 19.2f), Radial(50f, 36.5f, 19.2f, listOf(Stop(0f, Color(0x00FFFFFF)), Stop(0.62f, Color(0x8CFFFFFF)), Stop(1f, Color(0x00FFFFFF)))))

    /** Ground under the mark (drawn first, outside the layer transforms). Omit on tinted/coloured backgrounds. */
    val GROUND: List<Prim> = listOf(
        Prim("contactShadow", Ellipse(50f, 98.5f, 36f, 5.5f), Radial(50f, 98.5f, 36f, listOf(Stop(0f, Color(0x33161C54)), Stop(0.55f, Color(0x14161C54)), Stop(1f, Color(0x00161C54))))),
        Prim("caustic", Ellipse(50f, 99.4f, 15f, 2.6f), Radial(50f, 99.4f, 15f, listOf(Stop(0f, Color(0x6B6270FF)), Stop(0.5f, Color(0x293D4BF5)), Stop(1f, Color(0x003D4BF5))))))
}
