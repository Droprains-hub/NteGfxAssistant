using System;

namespace NteGfx
{
    // Palette skinning for the accessory parts. Host matrices are the same
    // 16 anchors used by PeachBodyMath; each palette joint is host[link.host]
    // multiplied by the selected extra-joint animation frame.
    public static class PeachExtraMath
    {
        public static void BuildPalette(float[] hostLinear, float[] hostTranslation,
            uint[] links, float[] moves, int frame, int extraCount,
            float[] paletteLinear, float[] paletteTranslation)
        {
            int paletteCount = links.Length / 2;
            for (int j = 0; j < paletteCount; j++)
            {
                int host = (int)links[j * 2];
                int extra = (int)links[j * 2 + 1];
                int moveBase = (frame * extraCount + extra) * 12;
                int hb = host * 9, ht = host * 3;
                int pb = j * 9, pt = j * 3;
                for (int r = 0; r < 3; r++)
                {
                    for (int c = 0; c < 3; c++)
                        paletteLinear[pb + r * 3 + c] =
                            hostLinear[hb + r * 3] * moves[moveBase + c] +
                            hostLinear[hb + r * 3 + 1] * moves[moveBase + 4 + c] +
                            hostLinear[hb + r * 3 + 2] * moves[moveBase + 8 + c];
                    paletteTranslation[pt + r] =
                        hostLinear[hb + r * 3] * moves[moveBase + 3] +
                        hostLinear[hb + r * 3 + 1] * moves[moveBase + 7] +
                        hostLinear[hb + r * 3 + 2] * moves[moveBase + 11] +
                        hostTranslation[ht + r];
                }
            }
        }

        public static void Skin(PeachExtraMesh mesh, float[] paletteLinear, float[] paletteTranslation,
            float[] outPositions, float[] outNormals)
        {
            float[] sp = mesh.Positions, sn = mesh.Normals;
            byte[] ids = mesh.PaletteIds, weights = mesh.Weights;
            int n = mesh.VertexCount;
            if (outPositions.Length < n * 3 || outNormals.Length < n * 3)
                throw new ArgumentException("extra skin output buffer too small");
            const float inv = 1f / 255f;
            for (int i = 0; i < n; i++)
            {
                float px = sp[i * 3], py = sp[i * 3 + 1], pz = sp[i * 3 + 2];
                float nx = sn[i * 3], ny = sn[i * 3 + 1], nz = sn[i * 3 + 2];
                float ox = 0f, oy = 0f, oz = 0f, onx = 0f, ony = 0f, onz = 0f;
                for (int s = 0; s < 4; s++)
                {
                    int byteWeight = weights[i * 4 + s];
                    if (byteWeight == 0) continue;
                    float w = byteWeight * inv;
                    int a = ids[i * 4 + s];
                    int lo = a * 9, to = a * 3;
                    float x = paletteLinear[lo] * px + paletteLinear[lo + 1] * py +
                              paletteLinear[lo + 2] * pz + paletteTranslation[to];
                    float y = paletteLinear[lo + 3] * px + paletteLinear[lo + 4] * py +
                              paletteLinear[lo + 5] * pz + paletteTranslation[to + 1];
                    float z = paletteLinear[lo + 6] * px + paletteLinear[lo + 7] * py +
                              paletteLinear[lo + 8] * pz + paletteTranslation[to + 2];
                    ox += w * x; oy += w * y; oz += w * z;
                    float rnx = paletteLinear[lo] * nx + paletteLinear[lo + 1] * ny +
                                paletteLinear[lo + 2] * nz;
                    float rny = paletteLinear[lo + 3] * nx + paletteLinear[lo + 4] * ny +
                                paletteLinear[lo + 5] * nz;
                    float rnz = paletteLinear[lo + 6] * nx + paletteLinear[lo + 7] * ny +
                                paletteLinear[lo + 8] * nz;
                    onx += w * rnx; ony += w * rny; onz += w * rnz;
                }
                float len = (float)Math.Sqrt(onx * onx + ony * ony + onz * onz);
                if (len > 1e-9f) { onx /= len; ony /= len; onz /= len; }
                else { onx = 0f; ony = 0f; onz = 1f; }
                outPositions[i * 3] = ox; outPositions[i * 3 + 1] = oy; outPositions[i * 3 + 2] = oz;
                outNormals[i * 3] = onx; outNormals[i * 3 + 1] = ony; outNormals[i * 3 + 2] = onz;
            }
        }
    }
}
