/*
 * 官方 BIP-0039 英文测试向量，取自 trezor/python-mnemonic（MIT）。
 * Copyright (c) 2013-2016 Pavol Rusnak
 * 数据固化于测试源码，运行时不得联网下载。
 */
package org.gapvault.core.backup.bip39

internal object Bip39OfficialVectors {

    class Vector(
        val entropyHex: String,
        val mnemonic: String,
    )

    val all: List<Vector> = listOf(
        Vector(
            entropyHex = "00000000000000000000000000000000",
            mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
        ),
        Vector(
            entropyHex = "7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f",
            mnemonic = "legal winner thank year wave sausage worth useful legal winner thank yellow",
        ),
        Vector(
            entropyHex = "80808080808080808080808080808080",
            mnemonic = "letter advice cage absurd amount doctor acoustic avoid letter advice cage above",
        ),
        Vector(
            entropyHex = "ffffffffffffffffffffffffffffffff",
            mnemonic = "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo wrong",
        ),
        Vector(
            entropyHex = "000000000000000000000000000000000000000000000000",
            mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon agent",
        ),
        Vector(
            entropyHex = "7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f",
            mnemonic = "legal winner thank year wave sausage worth useful legal winner thank year wave sausage worth useful legal will",
        ),
        Vector(
            entropyHex = "808080808080808080808080808080808080808080808080",
            mnemonic = "letter advice cage absurd amount doctor acoustic avoid letter advice cage absurd amount doctor acoustic avoid letter always",
        ),
        Vector(
            entropyHex = "ffffffffffffffffffffffffffffffffffffffffffffffff",
            mnemonic = "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo when",
        ),
        Vector(
            entropyHex = "0000000000000000000000000000000000000000000000000000000000000000",
            mnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art",
        ),
        Vector(
            entropyHex = "7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f7f",
            mnemonic = "legal winner thank year wave sausage worth useful legal winner thank year wave sausage worth useful legal winner thank year wave sausage worth title",
        ),
        Vector(
            entropyHex = "8080808080808080808080808080808080808080808080808080808080808080",
            mnemonic = "letter advice cage absurd amount doctor acoustic avoid letter advice cage absurd amount doctor acoustic avoid letter advice cage absurd amount doctor acoustic bless",
        ),
        Vector(
            entropyHex = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff",
            mnemonic = "zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo zoo vote",
        ),
        Vector(
            entropyHex = "9e885d952ad362caeb4efe34a8e91bd2",
            mnemonic = "ozone drill grab fiber curtain grace pudding thank cruise elder eight picnic",
        ),
        Vector(
            entropyHex = "6610b25967cdcca9d59875f5cb50b0ea75433311869e930b",
            mnemonic = "gravity machine north sort system female filter attitude volume fold club stay feature office ecology stable narrow fog",
        ),
        Vector(
            entropyHex = "68a79eaca2324873eacc50cb9c6eca8cc68ea5d936f98787c60c7ebc74e6ce7c",
            mnemonic = "hamster diagram private dutch cause delay private meat slide toddler razor book happy fancy gospel tennis maple dilemma loan word shrug inflict delay length",
        ),
        Vector(
            entropyHex = "c0ba5a8e914111210f2bd131f3d5e08d",
            mnemonic = "scheme spot photo card baby mountain device kick cradle pact join borrow",
        ),
        Vector(
            entropyHex = "6d9be1ee6ebd27a258115aad99b7317b9c8d28b6d76431c3",
            mnemonic = "horn tenant knee talent sponsor spell gate clip pulse soap slush warm silver nephew swap uncle crack brave",
        ),
        Vector(
            entropyHex = "9f6a2878b2520799a44ef18bc7df394e7061a224d2c33cd015b157d746869863",
            mnemonic = "panda eyebrow bullet gorilla call smoke muffin taste mesh discover soft ostrich alcohol speed nation flash devote level hobby quick inner drive ghost inside",
        ),
        Vector(
            entropyHex = "23db8160a31d3e0dca3688ed941adbf3",
            mnemonic = "cat swing flag economy stadium alone churn speed unique patch report train",
        ),
        Vector(
            entropyHex = "8197a4a47f0425faeaa69deebc05ca29c0a5b5cc76ceacc0",
            mnemonic = "light rule cinnamon wrap drastic word pride squirrel upgrade then income fatal apart sustain crack supply proud access",
        ),
        Vector(
            entropyHex = "066dca1a2bb7e8a1db2832148ce9933eea0f3ac9548d793112d9a95c9407efad",
            mnemonic = "all hour make first leader extend hole alien behind guard gospel lava path output census museum junior mass reopen famous sing advance salt reform",
        ),
        Vector(
            entropyHex = "f30f8c1da665478f49b001d94c5fc452",
            mnemonic = "vessel ladder alter error federal sibling chat ability sun glass valve picture",
        ),
        Vector(
            entropyHex = "c10ec20dc3cd9f652c7fac2f1230f7a3c828389a14392f05",
            mnemonic = "scissors invite lock maple supreme raw rapid void congress muscle digital elegant little brisk hair mango congress clump",
        ),
        Vector(
            entropyHex = "f585c11aec520db57dd353c69554b21a89b20fb0650966fa0a9d6f74fd989d8f",
            mnemonic = "void come effort suffer camp survey warrior heavy shoot primary clutch crush open amazing screen patrol group space point ten exist slush involve unfold",
        ),
    )
}
