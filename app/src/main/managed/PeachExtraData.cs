using System;
using System.IO;

namespace NteGfx
{
    // PBA1: accessory mesh (Wings/Streamers/Blossoms/Petal skirt) with the
    // original 42-joint palette and 432 frames of 21 extra-joint transforms.
    public sealed class PeachExtraMesh
    {
        public int VertexCount;
        public int IndexCount;
        public int PaletteCount;
        public int ExtraCount;
        public int FrameCount;
        public int AnchorCount;
        public int ClipCount;
        public float[] Positions;
        public float[] Normals;
        public byte[] Colors;
        public byte[] PaletteIds;
        public byte[] Weights;
        public int[] Indices;
        public uint[] Links;
        public float[] Moves;
        public float[] UVs;
        public bool HasUv;
        public bool HasPulseAtlas;

        public static PeachExtraMesh Load(string path)
        {
            byte[] data = File.ReadAllBytes(path);
            if (data.Length < 36 || data[0] != 'P' || data[1] != 'B' || data[2] != 'A' ||
                (data[3] != '1' && data[3] != '2'))
                throw new InvalidDataException("PeachExtra header invalid");
            bool hasUv = data[3] == '2';
            int vertices = BitConverter.ToInt32(data, 4);
            int indices = BitConverter.ToInt32(data, 8);
            int palette = BitConverter.ToInt32(data, 12);
            int extra = BitConverter.ToInt32(data, 16);
            int frames = BitConverter.ToInt32(data, 20);
            int anchors = BitConverter.ToInt32(data, 24);
            int clips = BitConverter.ToInt32(data, 28);
            int reserved = BitConverter.ToInt32(data, 32);
            if (vertices <= 0 || vertices > 300000 || indices <= 0 || indices > 2000000 ||
                palette != 42 || extra != 21 || frames != 432 || anchors != 16 || clips != 3 ||
                (reserved != 0 && !(hasUv && reserved == 1)) || indices % 3 != 0)
                throw new InvalidDataException("PeachExtra counts invalid");
            int posBytes = vertices * 12;
            int normalBytes = vertices * 12;
            int colorBytes = vertices * 4;
            int idBytes = vertices * 4;
            int weightBytes = vertices * 4;
            int indexBytes = indices * 4;
            int linkBytes = palette * 2 * 4;
            int moveBytes = frames * extra * 12 * 4;
            int uvBytes = hasUv ? vertices * 8 : 0;
            long expected = 36L + posBytes + normalBytes + colorBytes + idBytes + weightBytes +
                            indexBytes + linkBytes + moveBytes + uvBytes;
            if (data.Length != expected)
                throw new InvalidDataException("PeachExtra length invalid " + data.Length + " expected " + expected);
            var mesh = new PeachExtraMesh();
            mesh.HasPulseAtlas = reserved == 1;
            mesh.VertexCount = vertices;
            mesh.IndexCount = indices;
            mesh.PaletteCount = palette;
            mesh.ExtraCount = extra;
            mesh.FrameCount = frames;
            mesh.AnchorCount = anchors;
            mesh.ClipCount = clips;
            int offset = 36;
            mesh.Positions = new float[vertices * 3];
            Buffer.BlockCopy(data, offset, mesh.Positions, 0, posBytes);
            offset += posBytes;
            mesh.Normals = new float[vertices * 3];
            Buffer.BlockCopy(data, offset, mesh.Normals, 0, normalBytes);
            offset += normalBytes;
            mesh.Colors = new byte[colorBytes];
            Buffer.BlockCopy(data, offset, mesh.Colors, 0, colorBytes);
            offset += colorBytes;
            mesh.PaletteIds = new byte[idBytes];
            Buffer.BlockCopy(data, offset, mesh.PaletteIds, 0, idBytes);
            offset += idBytes;
            mesh.Weights = new byte[weightBytes];
            Buffer.BlockCopy(data, offset, mesh.Weights, 0, weightBytes);
            offset += weightBytes;
            mesh.Indices = new int[indices];
            Buffer.BlockCopy(data, offset, mesh.Indices, 0, indexBytes);
            offset += indexBytes;
            mesh.Links = new uint[palette * 2];
            Buffer.BlockCopy(data, offset, mesh.Links, 0, linkBytes);
            offset += linkBytes;
            mesh.Moves = new float[frames * extra * 12];
            Buffer.BlockCopy(data, offset, mesh.Moves, 0, moveBytes);
            offset += moveBytes;
            if (hasUv)
            {
                mesh.UVs = new float[vertices * 2];
                Buffer.BlockCopy(data, offset, mesh.UVs, 0, uvBytes);
                for (int i = 0; i < mesh.UVs.Length; i++)
                    if (float.IsNaN(mesh.UVs[i]) || float.IsInfinity(mesh.UVs[i]))
                        throw new InvalidDataException("PeachExtra uv invalid");
                mesh.HasUv = true;
            }
            for (int i = 0; i < mesh.Indices.Length; i++)
                if (mesh.Indices[i] < 0 || mesh.Indices[i] >= vertices)
                    throw new InvalidDataException("PeachExtra index invalid");
            for (int i = 0; i < mesh.PaletteIds.Length; i++)
                if (mesh.PaletteIds[i] >= palette)
                    throw new InvalidDataException("PeachExtra palette id invalid");
            for (int v = 0; v < vertices; v++)
            {
                int sum = mesh.Weights[v * 4] + mesh.Weights[v * 4 + 1] +
                          mesh.Weights[v * 4 + 2] + mesh.Weights[v * 4 + 3];
                if (sum != 255) throw new InvalidDataException("PeachExtra weights invalid at " + v);
                if (mesh.HasPulseAtlas && mesh.UVs[v*2]>.5f) {
                    int id=mesh.PaletteIds[v*4];
                    if (id<8 || id>17 || mesh.Weights[v*4]!=255 || mesh.UVs[v*2]>=.75f ||
                        mesh.UVs[v*2+1]<=0f || mesh.UVs[v*2+1]>=.5f)
                        throw new InvalidDataException("PeachExtra pulse atlas invalid");
                }
            }
            for (int i = 0; i < mesh.Links.Length; i += 2)
            {
                if (mesh.Links[i] >= anchors || mesh.Links[i + 1] >= extra)
                    throw new InvalidDataException("PeachExtra link invalid");
            }
            return mesh;
        }
    }
}
