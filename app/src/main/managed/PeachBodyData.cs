using System;
using System.IO;

namespace NteGfx
{
    // PBD1: compact body mesh produced by refpose/retarget_yuno.py from the PMO1
    // outfit (mask 8 only). Body vertices only use the 16 host anchors with
    // identity extra-joint transforms.
    public sealed class PeachBodyMesh
    {
        public int VertexCount;
        public int IndexCount;
        public int AnchorCount;
        public float[] Positions;   // metres, source model coordinates
        public float[] Normals;     // metres, source model coordinates
        public byte[] Colors;       // RGBA bytes
        public byte[] AnchorIds;    // N * 4, host anchor index 0..15
        public byte[] Weights;      // N * 4, 0..255 and sum to 255 per vertex
        public int[] Indices;
        public float[] UVs;         // N * 2 (only in PBD2)
        public bool HasUv;
        public bool GameMaterials;
        public bool AngelTextures;
        public struct Draw {
            public int Slot, FirstVertex, VertexCount, FirstIndex, IndexCount;
        }
        public Draw[] Draws;

        public static PeachBodyMesh Load(string path)
        {
            byte[] data = File.ReadAllBytes(path);
            if (data.Length < 20 || data[0] != 'P' || data[1] != 'B' || data[2] != 'D' ||
                (data[3] != '1' && data[3] != '2' && data[3] != '3' && data[3] != '4'))
                throw new InvalidDataException("PeachBody header invalid");
            bool hasUv = data[3] != '1';
            bool original = data[3] == '3' || data[3] == '4';
            int vertices = BitConverter.ToInt32(data, 4);
            int indices = BitConverter.ToInt32(data, 8);
            int anchors = BitConverter.ToInt32(data, 12);
            int reserved = BitConverter.ToInt32(data, 16);
            if (vertices <= 0 || vertices > 200000 || indices <= 0 || indices > 1000000 ||
                anchors != 16 || reserved != (original ? 4 : 0) || indices % 3 != 0)
                throw new InvalidDataException("PeachBody counts invalid");
            int posBytes = vertices * 12;
            int normalBytes = vertices * 12;
            int colorBytes = vertices * 4;
            int idBytes = vertices * 4;
            int weightBytes = vertices * 4;
            int indexBytes = indices * 4;
            int uvBytes = hasUv ? vertices * 8 : 0;
            int expected = 20 + posBytes + normalBytes + colorBytes + idBytes + weightBytes +
                           indexBytes + uvBytes;
            if (data.Length != expected+12*reserved)
                throw new InvalidDataException("PeachBody length invalid " + data.Length + " expected " + expected);
            var mesh = new PeachBodyMesh();
            mesh.VertexCount = vertices;
            mesh.IndexCount = indices;
            mesh.AnchorCount = anchors;
            var positionFloats = new float[vertices * 3];
            int offset = 20;
            Buffer.BlockCopy(data, offset, positionFloats, 0, posBytes);
            mesh.Positions = positionFloats;
            offset += posBytes;
            var normalFloats = new float[vertices * 3];
            Buffer.BlockCopy(data, offset, normalFloats, 0, normalBytes);
            mesh.Normals = normalFloats;
            offset = 20 + posBytes + normalBytes;
            mesh.Colors = new byte[colorBytes];
            Buffer.BlockCopy(data, offset, mesh.Colors, 0, colorBytes);
            offset += colorBytes;
            mesh.AnchorIds = new byte[idBytes];
            Buffer.BlockCopy(data, offset, mesh.AnchorIds, 0, idBytes);
            offset += idBytes;
            mesh.Weights = new byte[weightBytes];
            Buffer.BlockCopy(data, offset, mesh.Weights, 0, weightBytes);
            offset += weightBytes;
            mesh.Indices = new int[indices];
            Buffer.BlockCopy(data, offset, mesh.Indices, 0, indexBytes);
            if (hasUv)
            {
                int uvOffset = 20 + posBytes + normalBytes + colorBytes + idBytes + weightBytes + indexBytes;
                mesh.UVs = new float[vertices * 2];
                Buffer.BlockCopy(data, uvOffset, mesh.UVs, 0, uvBytes);
                for (int i = 0; i < mesh.UVs.Length; i++)
                    if (float.IsNaN(mesh.UVs[i]) || float.IsInfinity(mesh.UVs[i]))
                        throw new InvalidDataException("PeachBody uv invalid");
                mesh.HasUv = true;
            }
            for (int i = 0; i < mesh.AnchorIds.Length; i++)
                if (mesh.AnchorIds[i] >= anchors)
                    throw new InvalidDataException("PeachBody anchor id invalid");
            for (int i = 0; i < mesh.Indices.Length; i++)
                if (mesh.Indices[i] < 0 || mesh.Indices[i] >= vertices)
                    throw new InvalidDataException("PeachBody index invalid");
            mesh.GameMaterials=original;
            mesh.AngelTextures=data[3]=='4';
            mesh.Draws=new Draw[original ? reserved : 1];
            int[] slots={3,4,5,7};
            int v=0, k=0;
            for(int s=0;s<mesh.Draws.Length;s++) {
                int o=expected+12*s;
                int slot=original ? BitConverter.ToInt32(data,o) : -1;
                int vc=original ? BitConverter.ToInt32(data,o+4) : vertices;
                int ic=original ? BitConverter.ToInt32(data,o+8) : indices;
                if((original && slot!=slots[s]) || vc<=0 || vc>vertices-v ||
                    ic<=0 || ic>indices-k || ic%3!=0)
                    throw new InvalidDataException("PeachBody invalid section");
                mesh.Draws[s]=new Draw { Slot=slot, FirstVertex=v, VertexCount=vc, FirstIndex=k, IndexCount=ic };
                // Engine indices are relative to each section's own vertex array.
                if(original) for(int i=k;i<k+ic;i++) {
                    int local=mesh.Indices[i]-v;
                    if(local<0 || local>=vc) throw new InvalidDataException("PeachBody cross-section index");
                    mesh.Indices[i]=local;
                }
                v+=vc;
                k+=ic;
            }
            if(v!=vertices || k!=indices) throw new InvalidDataException("PeachBody incomplete sections");
            return mesh;
        }
    }
}
