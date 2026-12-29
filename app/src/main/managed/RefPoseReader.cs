using System;
using System.Runtime.InteropServices;

namespace NteGfx
{
    // The composed pose array moved in 4.0. Use the engine's own exported
    // matrix getter so that managed code does not depend on USkeletalMesh layout.
    public static class RefPoseReader
    {
        [StructLayout(LayoutKind.Sequential)]
        struct Matrix
        {
            public float M00, M01, M02, M03;
            public float M10, M11, M12, M13;
            public float M20, M21, M22, M23;
            public float M30, M31, M32, M33;
        }

        [DllImport("libUE4.so", EntryPoint = "_ZNK13USkeletalMesh24GetComposedRefPoseMatrixEi",
            CallingConvention = CallingConvention.Cdecl)]
        static extern Matrix GetComposedRefPoseMatrix(IntPtr asset, int index);

        public static float[] Read(IntPtr asset, int boneIndex, int boneCount)
        {
            if (asset == IntPtr.Zero) throw new ArgumentException("asset pointer is null", "asset");
            if (boneIndex < 0 || boneIndex >= boneCount || boneCount > 100000)
                throw new ArgumentOutOfRangeException("boneIndex");
            var m = GetComposedRefPoseMatrix(asset, boneIndex);
            return new[] { m.M00, m.M01, m.M02, m.M03, m.M10, m.M11, m.M12, m.M13,
                           m.M20, m.M21, m.M22, m.M23, m.M30, m.M31, m.M32, m.M33 };
        }
    }
}
