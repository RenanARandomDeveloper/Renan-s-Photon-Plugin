package net.renan.photonplugin.viewer.ui.load;

import net.renan.photonplugin.viewer.common.PreviewMode;

import java.util.Base64;

// Two small effects, one per edition, saved as base64 of the compressed NBT of an .fx file. LoadWarmup plays them once,
// so the first effect the user opens finds the loading code already used.
final class WarmupScenes {
    private static final String NEOFORGE = """
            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
            """;

    private static final String FORGE = """
            H4sIAAAAAAAC/81aDXQU1b2/m+xudpcQIkYl0nqsSrWlIQlJjEh2Zj9CIBI+TCJQDyXM7s5mB2d3lpnZkERr4+F5KCIIh1brZ7VU
            i61Sj4dyKAeIQfkoRSptPTyepT20h9J3Xm0t1drybH3/+5/d2Y+Z2Q2pr6c5Z7M7M/975977//r9f/d6CCknrr4BXlYEKUEIsXlI
            WXTQQ5xxTkh0rHATd3RwSWgNH1YVDzwudxFHnzqU5MnkefGkOtSxQntY0ImL2BNcnCdlfIOHuFWZSyhRSY67SJkQITdFI3NC4Qau
            te62xoZwXXNrKw+/mhrruAa+tSnKt97W1NzkJpNFKcyJSyVFUKFXB3052zx8jt13/yX25W0xN/GgQA98eO3pfHETu5UQduGRnZ50
            825J5bTmtkFmwe458D3EVMwsg+9h5tZ534LvdewIoX/6zKYs5WRVCIv8vLigqrxsNbdkY+7cJuHcCLG/P+81/8VLc59wfeUwOen6
            4KDpTEavWXj04L5zC0bFE2+azOSuB5zs5p9eZMNTJbOZ7G9/8gWcyey6KjqTg537VukzcRF3X5KT+YTaOc61JqDusJSICv0w1UhK
            xvdATykbqRAlKSkk+kHEo6iwLu28yA3pS1XVzSUiUjwoJeBhQoUxcL4933kPvkM+94pqG/EISjsfFuKcqMAFmYx9dAlRXhXivN6N
            K9uBM5GKh3g50Lhhpv7OniTPR3ThSel3puQBWC2HKK3jZebxx5+A36lkkpd9sAgOUhnho1xKVJdxYor3BadKblIRpk2UBjfVogNX
            Cv7Yhh2nmZ0fvM4869/I3gLfV8HaQxfM6c1L9TaNtE2Z3sb7vxfitA1b+86N2Gbykl/RNmzkbH224+DXH8CON8wso0LsjOd+jEJf
            fPwJmJpbm5owzKNtfrjwKGr0P6Ztpxr1fuePz+jrlav6wJa2NVTQ9wIu83Dg+zec0hcqKImS7AYl6IPAAQQeWck2NTWxK2/5C3Pq
            fx7EQcBvEJSNgjEYKTzEDxUcvPP3INifFew68SYKpoWY30ajKFixqwYEQ7pg247THhT0eNdSQe8Hhx7Bhb10bkFW8/NlLiKArUIY
            mqII8ZSIM+1JcmGeqqmcVMa5wYxDKnAr4iEuPi4o1B09pDLzs5tT+aIm4iPULDQTCVxvMBH/0IW4lYm0/f3Pe3B9vnj1BlT3iuoQ
            zgTUnm8i2Tbefata0ESm/fwftI33AgQnukzL7LUgoY97kRThiVMbr5s4QylZ0SItTN1OnYQanoc4wlIqoRaf4LPZCfrfM/rAG+dX
            ZyeIES87drwEFTjDQ+llLodQICQg+g1wIl05B5mUlKUQFxJEQR1iZ9XcS8DsHEqMS/KgkaQe3GyDBzYv+RU10YMbW7swOsW3xUDW
            JeeYsf+5bTEqM7b1/ktUxn/4z3uwPy0G2gbZZRich9jtPX+lAuwP963SX6ivg1NJxngZGjipGaUUauYOMkW76I0J4XsSvKIwu2ru
            dZByTg4Hd+MacYl+kfcfw9wHilA7ZClO15lOyRUHS5IFTgQXDYl8IkI1ZCOT+AQHlwF6B1JAlQKdUW/r4MKqJJMrlyye17eoc/Fd
            PX3tPb19/q6lC/wgFVHUcUhBX34xGeOMUj3dwb7gkq4l3VpfpaW0IXekEmHi6rkr0NvtD/YSG7GHU6JosxF3hE+qsV5eUUnmYhGn
            3JM77Wwa7OUH1ZTML9IfVKjaHXJt+odSn0x7Zn0/2OCsZALiRHVEAC3Kkd4YCMQkMUIDAa4s5KQIaEuGV0AS4WXiXJLk1qbo6oYg
            z8TnRaMAJcDwPXiJK3dsxd1fchGP1hSdxR0QRDEkwRtsaA5wC1JLSgHdSOF77loGCMYRB0GRvrMiGRtShDAkH6emQFiEyhinQN+i
            gBndRq6U+bg0wEeWx/gE3o/wETrcqCyEqb3qK+LI8zeSE1C0/JPnb97nf9MLDq05mOZfMJx+mRsA/7HocjSnS5YYXHg/xCFDl5Uh
            iAxhPhjj4H/RAMHm9m5Mkuzt5xZYJkn5T9/FaNb9p+9iBHzUXovR7NqcNgVJkjm5zI5tZqwOYP5z3nQW29y8qyYbJiGkYmgVN7Wj
            EE0YNLQu93hpWtMmlxfcHZaZn41GowWTYo7SrFSwZNVarz1JmecieX0bgQgDaqRtagZ4MC9Q3RKAghkAk7UqQFCikOA5GWNX7dUb
            aOzyguHT2DU6/KmXYLqTJDkkqJyIVjzFn+iHZCcvS3cLtpF+jD08+NyPaQ+jx37+D+zhuY2tFKVJ0ajCqx6QKKrpgzmLYmKaB+3T
            tlumgnwlsvVPv4r6+Z38Cupn8rYYKnH1+qlZTa9qYVHTM4OPonW8v38NCt1x/yUYtW3onxnsgeY5KyzNcmloMX2xt3yqhKNbA1CD
            Ws/DFFXnJzcYx3ARPXu3q/sJIi4KNkFFQlTASGXVgP3m06/SBleEaZiysgpHOBeSOXHQ83fVsIBGmIe0wdJrNymX+xE6VVKRYA98
            FsOnFR770tcQz4I2uIYmwbvhU0FIYGlO2ZKFUjCqKZlkGxhC9Jw7JrsMQc7CnQ7tzkFJuw0x4tD042O6O+XrgnnotfVoKRfrqtAI
            wPhRF0/d8heauJOCGo4VNYQS7x57+bP/bWkIYQ1re4+/th4NoRLCCV3bGTQImyM0Vlr5OR310jYrAKnRNkJrFwy4fIhb988Md3TL
            Y5uthsscnVmGr364c5/26jt/j2u1NQejFQyXuaQBSi+4CK7vg+lyYgAAJS0AqJphmP08VmGtJ8/QKozdKb9C7cEJdaog5qRBGDnW
            eezwuQWQ68TCkqxIlDVJHdz8XQVR1kZxAL9cUGM6eIfUW61AvePHNK8sFyJqjKbfnHsZF4LbNUICoJ2gZpojGrCZ+ZtBS1SgHBbh
            411btsJ3aOSrH0lWNa6UrXEp8MjWuPkQ/BoHuSIuJJbxMkCfdoGGgjBPKxo6/rgkqbFOCpaTkla/QEtnagADPVIqVevoZOmge6ke
            LFbZC6VVkfTPHKq8w5DLqvTlwJ4zkcaOFl4LpkLN6tAjKzPFHj5g3ttxGm3Hm/x2prjDB94TJ97EFiM0JWjFnNYipRVvLDGNOBOF
            zW647uMoqjUBy1KC74M1Tyl9ulQGypJPDMrOgDfwYZmLqrcbQW1UBKLHAtV6byxAteUZVAsaL4ZoP27wHSWIF/pjqpIbmF3KPUNd
            9G6RtON7vn46AiMKdvOFzcgYp70WyZhTx8fyyBi0nUmpAX8CLtFic5OWKoC7QsUEa8P+onMf/cUN+jqBt4AKg8s0IZ7lsBB8T4yn
            kGRyVIbFQkMsTu34ojed1RmLDtqomHDb2XoaZbEuZY9Eo/lUnSujKkuObrYJ/9h8a1NTJAwkWOuchtl1zY1cUx0X5fi61lBLKBJp
            nd04e3bIlLVjXtrUPvqN3XNG7/CuNWHt7r3hFPu1J19gE2eucRtYO3AkWhiT9B9SdRYx6Y6SvJvJQr0efNSaYMuPM/5kTuZ62EiF
            nFzVYogzZkycySjuf2xzHreVB1VN0PV/ATLOQ4gmMutOnimF3hioS4iBLyuJk3NLOJMUHkh8+lVLxAGwFDFv6K3zmMKrz6+mOm3b
            v+YrVil87vnVAdqm7SVXI6bwzxwfw6DqRI+wFeVVA0uPj1FXDmzwFLpy3uKYNPV/bk8HNt31zo0FlGw+dVjYSSa+wwu4PFqRsoJt
            kP1onmChVMuwhcyD1+3NYtlqxLKfh88q+FwJiwNNAlBwBC7B55da0+AaeBYghFJWiG1r4UMx73QNtIfywDPzteFzzF5ASz5Nmjnt
            8RaA58AJ+AAIDn4aHoNosAl+h+EF16dfACx9sAVk7tNCiYF2dCyXZDEyMebRaJr+5usPGwg/17xBSHLg31aUX4WB8jPp+Sn/xjzO
            riyfs7MXcHaAc005uxI+6j22e05J6zyAANEWOvDutlgx63RcVp269sWPrKoNICAQQR++bi+639I0oun9+/skl2wsMTn/VchN2qwY
            mbH3ipKqfo+9Nm+EOfQHQCkc4TN7u9HZh2CvgFrs61OlrB/N0CICs/3DnyBL7Fs/FadxW3WoVMwbO/rKZ4jOmZaYJ/uDQ48Um2ce
            N/SaEeDDlpqVJmAXDafw/WufxXleB/OlU7jv3W3FdF/qjd5X6wqSkJH+tUP2zCF/YaPBSP5qoLqQ/A00F5K/hPzLUWwRQnaidOnI
            wNO/K8+jS8EmMzypLY8nJRme1EUm43cXABZEINOSMUmVErfjXaVe49hnSaE142JUbZfBqJpEEmYeUl8hSsgYIomBPzWBAhfBLaxo
            UcdlEaIN1x824iATRrLUjqQJL0l3DvOhRU7keMzjRY+iO2s0ti1feBQ9amHw0WzkqKq5F+kAWCZ0uy/VT8fwApvclowH7I4gZolq
            HTMUh9A2sOV5ubRomi6baBVDtqcsqhgTYffg28i0AYQP86ZMG7VlfErJ04MDx3YjeSrS0gX2+Tcd2Wma56nBi8UpPJKh8MYDjbRK
            GbY3cVGB/8orumnBiGr8cmHRna6tvecoi5JTdFNGHluMFEAhVwYKtUGftDSn1sakJdne4XOFGAzgTrBag0a0SbATrq+A64egG2ga
            pJhsC3x+rXURGNTgEYVNWtxNSILC57JH7qjMQyxKhId80CEU1GtTHEUZpGIxFW1sh0YQBbhkrml48A76idUOyEhxl7zpbL1FHmJD
            i36GXjM7zT9+ePIM6mGGRuCbwx2TADQawS340IEnn/+N4QBD0Url4H8WZm2z7qdfiGN8A20bwbiOW4rl8m6McHbKm01sI4n59Vvn
            jcm1FB1gG/RJ9/0BDx/csOhnl08FlKrA/MaBsr+l+Mo8TNItCO3gxhtPocL/qpGobCs9SpFxkn5xE4ZJqBMwlnLOGWgVyR2nLTeu
            aKe4dQ/b/LTj/e9uw45nHtmpC92+fqqEgnd/6iXsGHa1sOM3pm23YDestw99PuPMR/wbC1Sk0yCfBRrESOkSndJVmprMKN2SacrE
            37rrqizX/wud+3CZFpZV0hVoS8c3poX9clZoqrZxyHxPE2JtG1txLb/gaizcoTGhjIkJZWwzp4xtFpQxKUoZ695VnvGuY0dOvm1F
            zHQXIYvLssXb1aZkMRT/5mQxrFSGLK7oUWUe9kk+KcY4F8EUaG/uDadQMZSDoIrp0I7xMK9//YGsJ7z504soBBQMesKY5j1s44sf
            GblnSx5+5Bt7/ZSHP/byVwcmDrLpKQeLcxXlcBbCeI4ifbfg3IR2N+ecRLm/vd0UkdtyEbnNjFeuRSidJpcx+GUYZnMAP6mXMpFi
            KgzAoShF3D1r5XjBVcmomjRWrZ17Oiy9+s4XP0KvrjpzDVakwuDbqPIp1z6bFZqlbe0zf9POv7HpspWBb0vwqaj7sQ1U6GhLNCLQ
            jil1N14o6O9667xlqiIFzPXbtJBA5pqdWfaJMNewzTx+5toGqFUP2Vt3nCb/RrskptZcE0wpqhTvoaWinN0qcWLtKGP5lUoIlEeH
            1ulfEFXg8BotuKmibcyIxb5UTvzSokJ6lUZ6Gh8jE4l2lF4pjHZgXQUpMxtZ7b0CpemvgqWCMiBeEJuhY23YTiUV6lihUHSVCjUU
            nn626QOrxHGWOCCsmh1+brg11My3zInUzQ63ttY1N4dg86Glma+Lws3GlpbonFtbePMjw7BfTUtSOliTzYedjTezD8zfxXZtajc9
            Mny2fjoeML35j89gUYQoKXP42SLfeYvkO3upfAfHXi02Ry8n35mUnt+cGxm/gX3c+6OdVo43wYNx/29Rf4t3z8RLav+kd260iKOO
            y0kOvguRu8dbG7j1gAspxBfzb/TByadPINCycy/Exx1o2W0ARvRAC3xwetD/B3J6TprbMAAA
            """;

    private WarmupScenes() {
    }

    static byte[] bytes(PreviewMode mode) {
        return Base64.getMimeDecoder().decode(mode == PreviewMode.NEOFORGE ? NEOFORGE : FORGE);
    }
}
