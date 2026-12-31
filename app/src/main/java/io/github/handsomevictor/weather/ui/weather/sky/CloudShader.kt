package io.github.handsomevictor.weather.ui.weather.sky

import org.intellij.lang.annotations.Language

/** How strong the beams are beside the sun, how fast they fade with every width of the page, and how much of them is left behind the texts. */
internal const val BEAMS = 0.22f
internal const val BEAMS_FADE = 1.9f
internal const val BEAMS_BEHIND_TEXT = 0.4f

/**
 * Clouds, fog and the light of the sun. Clouds are several layers of soft noise, see "fractal Brownian motion". They are drawn small and
 * then enlarged, because nothing in them has an edge: that needs a sixteenth of the work.
 *
 * The colours are premultiplied, as everywhere in Android.
 */
@Language("AGSL")
internal const val CLOUD_SHADER = """
uniform float2 size;
uniform float seconds;
uniform float cover;
uniform float fog;
uniform float rain;
uniform float slant;
uniform float sun;
uniform float2 sunAt;
uniform float cloudWay;
uniform float strength;
uniform float2 textEnd;
layout(color) uniform half4 bright;
layout(color) uniform half4 dark;
layout(color) uniform half4 sunlight;

float hash(float2 p) {
  float3 q = fract(float3(p.xyx) * 0.1031);
  q += dot(q, q.yzx + 33.33);
  return fract((q.x + q.y) * q.z);
}

float noise(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  float2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
  return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}

float layers(float2 p) {
  float value = 0.0;
  float weight = 0.5;
  for (int i = 0; i < 5; i++) {
    value += weight * noise(p);
    p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + 17.7;
    weight *= 0.5;
  }
  return value / 0.96875;
}

half4 main(float2 xy) {
  float2 p = xy / size.x;

  // The beams of the sun, which is outside of the picture. They change slowly.
  float2 way = p - sunAt;
  float beams = noise(float2(atan(way.y, way.x) * 7.0, seconds * 0.15)) * noise(float2(atan(way.y, way.x) * 13.0 + 7.0, seconds * 0.11));
  // Behind the texts there is less of them, and of the clouds too. That needs less shade, so the sky keeps its colour.
  float open = max(smoothstep(textEnd.y, textEnd.y + 0.3, p.x), smoothstep(textEnd.x, textEnd.x + 0.12, xy.y / size.y));
  float glow = sun * smoothstep(0.08, 0.5, beams) * $BEAMS * exp(-length(way) * $BEAMS_FADE) * mix($BEAMS_BEHIND_TEXT, 1.0, open);

  // Clouds are flat. On their way they slowly change their shape.
  float2 place = float2((p.x - cloudWay) * 1.5, p.y * 2.7 + 3.1);
  float2 bend = float2(layers(place * 0.9 + 5.2 + seconds * 0.02), layers(place * 0.9 + 9.7 - seconds * 0.015));
  float here = layers(place * 1.25 + bend * 0.9);
  float towardsLight = layers((place + float2(0.10, -0.14)) * 1.25 + bend * 0.9);
  float density = smoothstep(0.74 - 0.52 * cover, 0.98 - 0.42 * cover, here);
  // The more of them there are, the less of one can be seen.
  float lit = clamp(0.55 + (here - towardsLight) * mix(3.4, 2.1, cover), 0.0, 1.0);
  half4 cloud = mix(dark, bright, half(lit));
  cloud *= half(density * strength * (0.72 + 0.28 * lit) * mix(0.5, 1.0, open));

  half4 color = sunlight * half(glow);
  color = cloud + color * (1.0 - cloud.a * 0.8);

  // Fog: wide soft bands that pass each other.
  if (fog > 0.0) {
    float bands = layers(float2(p.x * 0.7 - seconds * 0.04, p.y * 2.2)) * 0.6 + layers(float2(p.x * 1.0 + seconds * 0.03, p.y * 3.1 + 4.0)) * 0.4;
    half4 mist = bright * half(fog * (0.18 + 0.42 * smoothstep(0.3, 0.7, bands)));
    color = mist + color * (1.0 - mist.a);
  }

  // The drops of heavy rain that are too far away to be seen one by one.
  if (rain > 0.0) {
    float x = p.x - slant * p.y;
    float veil = noise(float2(x * 46.0, p.y * 2.2 - seconds * 3.1)) * noise(float2(x * 9.0 + 3.0, p.y * 0.9 - seconds * 1.3));
    half4 curtain = bright * half(rain * smoothstep(0.12, 0.75, veil) * 0.34);
    color = curtain + color * (1.0 - curtain.a);
  }
  return color;
}
"""
