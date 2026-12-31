package io.github.handsomevictor.weather.ui.globe

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader.TileMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import io.github.handsomevictor.weather.domain.globe.Direction
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeView

/** The pictures that are always there: the coast lines, and the borders when the user wants them. */
internal class GlobeLines(val coast: GlobePicture, val borders: GlobePicture?)

/**
 * One or two pictures of the weather, and how much each of them counts. Together at most 1, with less the globe shines through.
 *
 * @param detailed takes the place of a part of one of them.
 */
internal class GlobeValues(
    val before: GlobePicture, val beforeShare: Float, val after: GlobePicture?, val afterShare: Float,
    val detailed: GlobePicture? = null, val detailedShare: Float = 0f,
) {
    /** The value that the colour of a place stands for, from 0 to 1. */
    fun shareAt(place: GeoPoint): Double {
        fun part(picture: GlobePicture?, share: Float) = if (picture == null || share == 0f) 0.0 else picture.shareAt(place) * share
        return (part(before, beforeShare) + part(after, afterShare) + part(detailed, detailedShare)) / (beforeShare + afterShare + detailedShare)
    }
}

/**
 * Draws the globe. For every pixel of the screen the graphics chip calculates which place on Earth is there, in the same way as
 * [GlobeView.placeAt], and mixes the colours of the weather, the land and the lines.
 *
 * It keeps the last pictures of the weather: while they fade out, they are drawn although they do not fit to the time any more.
 */
internal class GlobePainter(colors: GlobeColors, ramp: GlobeRamp?) {
    private val shader = RuntimeShader(GLOBE_SHADER)
    private val brush = ShaderBrush(shader)
    private var lines: GlobeLines? = null
    private var before: GlobePicture? = null
    private var after: GlobePicture? = null
    private var detailed: GlobePicture? = null

    init {
        val empty = BitmapShader(createBitmap(1, 1, Bitmap.Config.ALPHA_8), TileMode.CLAMP, TileMode.CLAMP)
        for (name in listOf("before", "after", "detailed", "coast", "borders")) shader.setInputBuffer(name, empty)
        shader.setInputShader("ramp", ramp?.toShader() ?: empty)
        shader.setColorUniform("sea", colors.sea.toArgb())
        shader.setColorUniform("land", colors.land.toArgb())
        shader.setColorUniform("ink", colors.line.toArgb())
        shader.setColorUniform("halo", colors.halo.toArgb())
        shader.setFloatUniform("edgeShade", if (colors.isDark) 0.45f else 0.22f)
        shader.setFloatUniform("shares", 0f, 0f, 0f)
    }

    /**
     * @param values null to keep the last ones.
     * @param colorful how much of the weather can be seen, from 0 to 1.
     * @param opacity of the whole globe.
     */
    fun DrawScope.draw(view: GlobeView, lines: GlobeLines, values: GlobeValues?, colorful: Float, opacity: Float, density: Float) {
        use(lines)
        if (values != null) use(values)
        shader.setFloatUniform("center", view.centerX.toFloat(), view.centerY.toFloat())
        shader.setFloatUniform("radius", view.radius.toFloat())
        shader.setDirection("right", view.right)
        shader.setDirection("up", view.up)
        shader.setDirection("front", view.front)
        shader.setFloatUniform("colorful", colorful)
        shader.setFloatUniform("opacity", opacity)
        shader.setFloatUniform("lineWidth", LINE_WIDTH * density / 2)

        // Only the pixels with a globe on them cost something.
        val left = (view.centerX - view.radius - 1).toFloat().coerceAtLeast(0f)
        val top = (view.centerY - view.radius - 1).toFloat().coerceAtLeast(0f)
        val right = (view.centerX + view.radius + 1).toFloat().coerceAtMost(size.width)
        val bottom = (view.centerY + view.radius + 1).toFloat().coerceAtMost(size.height)
        if (right > left && bottom > top) drawRect(brush, Offset(left, top), Size(right - left, bottom - top))
    }

    private fun use(new: GlobeLines) {
        if (lines === new) return
        if (lines?.coast !== new.coast) shader.setInputBuffer("coast", new.coast.smooth)
        // Its pixels are more than a distance, so they must not be mixed.
        if (new.borders != null) shader.setInputBuffer("borders", new.borders.exact)
        shader.setFloatUniform("showsBorders", if (new.borders != null) 1f else 0f)
        lines = new
    }

    private fun use(values: GlobeValues) {
        if (before !== values.before) shader.setInputBuffer("before", values.before.smooth)
        if (values.after != null && after !== values.after) shader.setInputBuffer("after", values.after.smooth)
        if (values.detailed != null && detailed !== values.detailed) shader.setInputBuffer("detailed", values.detailed.smooth)
        before = values.before
        after = values.after ?: after
        detailed = values.detailed ?: detailed
        shader.setFloatUniform(
            "shares", values.beforeShare, if (values.after == null) 0f else values.afterShare, if (values.detailed == null) 0f else values.detailedShare,
        )
    }

    private fun GlobeRamp.toShader(): BitmapShader {
        val pixels = IntArray(RAMP_SIZE) { colorAt(it / (RAMP_SIZE - 1.0)).toArgb() }
        val bitmap = Bitmap.createBitmap(pixels, RAMP_SIZE, 1, Bitmap.Config.ARGB_8888)
        return BitmapShader(bitmap, TileMode.CLAMP, TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }

    private companion object {
        const val RAMP_SIZE = 256

        /** In dp. */
        const val LINE_WIDTH = 0.8f
    }
}

private fun RuntimeShader.setDirection(name: String, value: Direction) =
    setFloatUniform(name, value.x.toFloat(), value.y.toFloat(), value.z.toFloat())

/**
 * In AGSL. The position of a pixel of a picture is that of its middle: the first one is at 0.5.
 *
 * Everything that decides about a position is a float. A half is too coarse for a picture with 2880 columns.
 */
internal const val GLOBE_SHADER = """
uniform shader before;
uniform shader after;
uniform shader detailed;
uniform shader ramp;
uniform shader coast;
uniform shader borders;
uniform float2 center;
uniform float radius;
uniform float3 right;
uniform float3 up;
uniform float3 front;
uniform float3 shares;
uniform float colorful;
uniform float showsBorders;
uniform float opacity;
uniform float lineWidth;
uniform float edgeShade;
layout(color) uniform half4 sea;
layout(color) uniform half4 land;
layout(color) uniform half4 ink;
layout(color) uniform half4 halo;

const float PI = 3.14159265;
const float REACH = 0.00872665; // The pictures of the lines know distances up to half a degree.

// atan(y, x). The built-in one may be wrong by 1/1000, which is some pixels when the globe is large. This one: 2 millionths.
float angle(float y, float x) {
    float2 size = abs(float2(x, y));
    float slope = min(size.x, size.y) / max(max(size.x, size.y), 1e-9);
    float square = slope * slope;
    float result = slope * (0.99997722 + square * (-0.3326228 + square * (0.19354019 + square * (-0.11642604
        + square * (0.0526469 - square * 0.01171897)))));
    if (size.y > size.x) result = PI / 2.0 - result;
    if (x < 0.0) result = PI - result;
    return y < 0.0 ? -result : result;
}

// How much of a pixel a line covers. The distance is measured on the ground. Towards the edge of the globe the ground is seen from
// the side: lines get thinner there and disappear in the end.
float stroke(float apart, float width, float height) {
    float reach = REACH * radius;
    float wide = min(width, reach * 0.5);
    float soft = min(0.75 / max(height, 0.01), reach - wide);
    return (1.0 - smoothstep(wide - soft, wide + soft, apart * radius)) * min(1.0, wide * height / 0.75);
}

// The distance to the nearest border, from the 4 pixels around. A pixel is 4 * distance + 2 * (a border crosses the way to the pixel
// below) + (it crosses the way to the right). Pixels on the other side of a border count as negative, so that the way from one side
// to the other goes through 0.
float distanceToBorder(float2 spot) {
    float2 corner = floor(spot - 0.5) + 0.5;
    float2 part = spot - corner;
    float4 pixels = floor(255.0 * float4(
        borders.eval(corner).a,
        borders.eval(corner + float2(1.0, 0.0)).a,
        borders.eval(corner + float2(0.0, 1.0)).a,
        borders.eval(corner + float2(1.0, 1.0)).a) + 0.5);
    float4 near = floor(pixels / 4.0) / 63.0
        * float4((1.0 - part.x) * (1.0 - part.y), part.x * (1.0 - part.y), (1.0 - part.x) * part.y, part.x * part.y);
    // 1 when there is no border in between.
    float top = 1.0 - mod(pixels.x, 2.0);
    float bottom = 1.0 - mod(pixels.z, 2.0);
    float left = 1.0 - mod(floor(pixels.x / 2.0), 2.0);
    float side = 1.0 - mod(floor(pixels.y / 2.0), 2.0);
    // The same between any two of the pixels, also around the corner. From 1 or 0 to 1 or -1.
    float xy = 2.0 * max(top, left * bottom * side) - 1.0;
    float xz = 2.0 * max(left, top * side * bottom) - 1.0;
    float yw = 2.0 * max(side, top * left * bottom) - 1.0;
    float zw = 2.0 * max(bottom, left * top * side) - 1.0;
    float xw = 2.0 * max(top * side, left * bottom) - 1.0;
    float yz = 2.0 * max(top * left, side * bottom) - 1.0;
    float first = max(dot(near, float4(1.0, xy, xz, xw)), dot(near, float4(xy, 1.0, yz, yw)));
    float second = max(dot(near, float4(xz, yz, 1.0, zw)), dot(near, float4(xw, yw, zw, 1.0)));
    return max(0.0, max(first, second)) * REACH;
}

// Where to read a picture for a smooth surface through 4 x 4 pixels (cubic B-spline). 4 readings are enough, because each one mixes 4 pixels
// itself. x and y are the upper left one, z and w the lower right one.
float4 corners(float2 texel, out float4 weights) {
    float2 cell = floor(texel);
    float2 part = texel - cell;
    float2 rest = 1.0 - part;
    float2 w0 = rest * rest * rest / 6.0;
    float2 w1 = (4.0 + part * part * (3.0 * part - 6.0)) / 6.0;
    float2 w3 = part * part * part / 6.0;
    float2 w01 = w0 + w1;
    float2 w23 = 1.0 - w01;
    weights = float4(w01.x * w01.y, w23.x * w01.y, w01.x * w23.y, w23.x * w23.y);
    return float4(cell - 0.5 + w1 / w01, cell + 1.5 + w3 / w23);
}

half4 main(float2 position) {
    float2 spot = (position - center) / radius;
    spot.y = -spot.y;
    float away = length(spot);
    float cover = clamp((1.0 - away) * radius + 0.5, 0.0, 1.0) * opacity;
    if (cover <= 0.0) return half4(0.0);
    spot /= max(away, 1.0);
    float height = sqrt(max(0.0, 1.0 - dot(spot, spot)));
    float3 place = right * spot.x + up * spot.y + front * height;
    float2 turn = float2(angle(place.y, place.x) / (2.0 * PI) + 0.5, 0.5 - angle(place.z, length(place.xy)) / PI);

    float inland = (2.0 * float(coast.eval(turn * float2(2880.0, 1440.0)).a) - 1.0) * REACH;
    float3 color = mix(float3(sea.rgb), float3(land.rgb), clamp(inland * radius + 0.5, 0.0, 1.0));

    float together = shares.x + shares.y + shares.z;
    if (colorful > 0.0 && together > 0.0) {
        float4 weights;
        float value = 0.0;
        if (shares.x + shares.y > 0.0) {
            float4 at = corners(turn * float2(1440.0, 720.0) - 0.5, weights);
            if (shares.x > 0.0) value += shares.x
                * dot(weights, float4(before.eval(at.xy).a, before.eval(at.zy).a, before.eval(at.xw).a, before.eval(at.zw).a));
            if (shares.y > 0.0) value += shares.y
                * dot(weights, float4(after.eval(at.xy).a, after.eval(at.zy).a, after.eval(at.xw).a, after.eval(at.zw).a));
        }
        if (shares.z > 0.0) {
            float4 at = corners(turn * float2(3600.0, 1800.0) - 0.5, weights);
            value += shares.z
                * dot(weights, float4(detailed.eval(at.xy).a, detailed.eval(at.zy).a, detailed.eval(at.xw).a, detailed.eval(at.zw).a));
        }
        float4 tint = float4(ramp.eval(float2(value / together * 255.0 + 0.5, 0.5))) * min(1.0, together) * colorful;
        color = tint.rgb + color * (1.0 - tint.a);
    }

    float shore = abs(inland);
    float lines = stroke(shore, lineWidth, height);
    float around = stroke(shore, lineWidth * 2.0, height);
    if (showsBorders > 0.0) {
        float border = distanceToBorder(turn * float2(2880.0, 1440.0));
        lines = max(lines, stroke(border, lineWidth * 0.75, height));
        around = max(around, stroke(border, lineWidth * 1.75, height));
    }
    color = mix(color, float3(halo.rgb), around * 0.5);
    color = mix(color, float3(ink.rgb), lines);

    float fall = 1.0 - sqrt(height);
    color *= 1.0 - edgeShade * fall * sqrt(fall);
    return half4(float4(color, 1.0) * cover);
}
"""
