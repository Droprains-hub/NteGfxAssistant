package com.yunxi.ntegfx.wuwa

// Public PC component identifiers (Woju25/WuWa_MOD_WojuFixer, StableHashes.json).
// A missing or ambiguous component is never inferred from its position in the list.
internal object PcProfiles {
    data class Profile(val key:String, val name:String, private val colors:String) {
        val diffuse=colors.split(' ')
    }
    val profiles=mapOf(
        "2738a0f0" to Profile("Aimisi","Aemeath","34d0acfd e341a037 0454fc47 f58624fb 3a5a08ac 9c0c016b 1d31d19d ec96a652"),
        "c7aae00c" to Profile("Aogusita","Augusta","36d75345 c2492522 3153462b d7d7a406 c613797e 8d61b0da 0136425d b6c382a8"),
        "5432f939" to Profile("Kanteleila","Cantarella","3ebe428b b8fe5f0a 2c488db0 787c92b8 b6deb6c2 9986ce50 5bbb1f80 76a3b6f4"),
        "4ba716ae" to Profile("Kamola","Carlotta","fc76838a 6a96ee48 fd016c75 c7918746"),
        "afa1587c" to Profile("QianXia","Chisa","15cddd7c d6d66a07 a620843e 662f126a e783ca72 cd006f06 1131e4c1"),
        "e57c9380" to Profile("Xiaokong","Ciaccona","10d1aeac 342dcbc3 6f620405 24af21ae f58c741e 5a41b6fa ed5511fe 1f746639"),
        "3765f0a6" to Profile("Calbrena","Galbrena","3c29f760 d30b1a7a 73e396e6 722aab39 153bf11f aa8d8af5 205adb6b"),
        "f8b55eeb" to Profile("Younuo","Iuno","eb383fa1 b399ecff 8e0e454d 5815b5b3 eb65da67 8390ce3a 36921691"),
        "5b33088a" to Profile("Lupa","Lupa","3ba4af04 3cf552bd bbb18270 312fc5e4 8f9bacd2 b7a16140 1443c0c0"),
        "f16f00ed" to Profile("Luhesi","Luuk","ee87d588 9b6c0a01 205a6c11 1aab24c3 51e24364 71659245 dc3785f8 6946794b"),
        "0c33d628" to Profile("Linnai","Lynae","b0e8646a 7065b0be 2e60ca6c 60caec0b 23d9b128 70ee685f 37cdf366 c84b599c"),
        "691e4f5f" to Profile("Mone","Mornye","448e8475 e5aaf214 82e6ec0c 201f9795 adb701fd d5e47035 2d26a8fe 45658d90"),
        "026f7616" to Profile("Feibi","Phoebe","eeefa6b0 06b39fed 620fd27a 78fa07fc 0758a784 1bc4da29 cb5eca8c 45658d90"),
        "2819cef7" to Profile("Fuluoluo","Phrolova","584e289f 5ef9b4d3 183fe440 d8121963 dd620352 5052ee31"),
        "8b386efa" to Profile("PlayerMale","RoverM","7de9f13a 9ac598b5 6bc458a2 5606456f -"),
        "4d3d06a6" to Profile("PlayerFemale","RoverF","072b55de aea47749 2f7833ec 7ff2811a d9282cd3 -"),
        "0266ab77" to Profile("Shouanren","Shorekeeper","13baf2f6 529645a1 5aa61d2f d2f2fe3e 4b0e4779 fb389390 6e3d31e6"),
        "5634b8f2" to Profile("Qiuyuan","Qiuyuan","4977b68f 18184205 e4dfca63 d30d805c aed40665 b5c941de 66e6fa10"),
        "ed536543" to Profile("XiangLiYao","XiangliYao","19190a12 312a23b3 c5e3d837 77fc9adf 0f2ce004 12f7f3a3 - 548b37ed")
    )
}
