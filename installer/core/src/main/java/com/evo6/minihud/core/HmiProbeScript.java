package com.evo6.minihud.core;

/** tools/probe/hmi-who-sends.sh 의 내용(Base64). 생성: python3 tools/probe/gen-java.py — 직접 고치지 말 것. */
final class HmiProbeScript {
    private HmiProbeScript() {}
    static final String B64 =
        "IyEvYmluL2tzaAojIGhtaS13aG8tc2VuZHMuc2gg4oCUIOyInOyglSDrgrTruYTqsIAgSFVEKEhVRFRlcm1pbmFsIDgyLzAwKeuh" +
        "nCDqt7jrpqzripQg66qF66C57J2EICLslrTripAg7ZSE66Gc7IS47IqkIuqwgCDrs7TrgrTripTsp4Ag7LC+6riwIOychO2VnCDs" +
        "oJXrs7Qg7IiY7KeRLgojIO2XpOuTnOycoOuLmyhRTlgpIFNTSCDshbjsl5DshJwg7Iuk7ZaJLiDsnb3quLDrp4wg7ZWoIOKAlCDs" +
        "i5zsiqTthZwg7YyM7J287J2EIOqzoOy5mOqxsOuCmCDtlITroZzshLjsiqTrpbwg6rG065Oc66as7KeAIOyViuydjC4KIwojICAg" +
        "7IKs7JqpOiAga3NoIC90bXAvaG1pLXdoby1zZW5kcy5zaCBb7Lac66Cl7Y+0642UXSBbY29weV0KIyAgICAgICAgICDstpzroKXt" +
        "j7TrjZQg6riw67O4IC90bXAvaG1pcHJvYmUg4oaSIOyViCDrkJjrqbQgL2Rldi9zaG1lbS9obWlwcm9iZSwgL3Zhci90bXAvaG1p" +
        "cHJvYmUuIOyyqyDspITsl5AgT1VURElSPeKApiDstpzroKUuCiMgICAgICAgICAgY29weSDrpbwg67aZ7J2066m0IOu2hOyEneya" +
        "qSDrsJTsnbTrhIjrpqwoSG1pTWFpbjNELCBsaWJzeXNfZHNpX2NvbGlicnkqLCDrgrTruYQg7ZuE67O0KeuPhCDrs7Xsgqwo7IiY" +
        "7IutIE1CLCDqs7XqsIQg7ZmV7J24KS4KIyAgIOqysOqzvDogIOy2nOugpe2PtOuNlOydmCDthY3siqTtirgg7YyM7J2865OkKOyV" +
        "seydmCAnSE1JIO2UhOuhnOyEuOyKpCDsiJjsp5En7J20IO2VnCDtjIzsnbzroZwg66qo7JWEIOyYtCkuCiMKIyDsiJjsp5HtlZjr" +
        "ipQg6rKDCiMgICBwcy50eHQgICAgICAgICAg66qo65OgIO2UhOuhnOyEuOyKpCArIOyLpO2WiSDsnbjsnpAgKHBpZGluIGFyZykK" +
        "IyAgIHRocmVhZHMudHh0ICAgICDtlITroZzshLjsiqQv7Iqk66CI65OcIOyDge2DnCAocGlkaW4pCiMgICBuYW1lcy50eHQgICAg" +
        "ICAg7J2066aEIOu2meydgCDssYTrhJAgKC9kZXYvbmFtZS9sb2NhbCwgZ2xvYmFsKSDigJQgRFNJIOyEnOuyhCDsnbTrpoQg7ZmV" +
        "7J24CiMgICBkc2lfdXNlcnMudHh0ICAgbGlic3lzX2RzaV9jb2xpYnJ5IOulvCDsmKzrprAg7ZSE66Gc7IS47IqkIOuqqeuhnSg9" +
        "IE1PU1Qg7ISc67KE7JmAIERTSeuhnCDrp5DtlZjripQg7ZuE67O0KQojICAgbWVtXzxwaWQ+LnR4dCAgIOq3uCDtm4Trs7Trk6Ts" +
        "nZgg66mU66qo66asIOuntSjsmKzrprAg65287J2067iM65+s66asIOyghOyytCkKIyAgIGZkc188cGlkPi50eHQgICDqt7gg7ZuE" +
        "67O065Ok7J2YIOyXsOqysChmZC/ssYTrhJApIOKAlCDriITqsIAgTU9TVCDshJzrsoTsl5Ag67aZ7Ja0IOyeiOuKlOyngAojICAg" +
        "bW9zdC50eHQgICAgICAgIE1PU1Qg6rSA66CoIO2UhOuhnOyEuOyKpCjsnbTrpoTsl5AgbW9zdC9kc2kpCiMgICBmaWxlcy50eHQg" +
        "ICAgICAgSG1pTWFpbjNEwrdEU0kg65287J2067iM65+s66aswrfrgrTruYQg67CU7J2064SI66asIOychOy5mOyZgCDtgazquLAK" +
        "IyAgIHN1bXMudHh0ICAgICAgICDqt7gg7YyM7J2865Ok7J2YIO2VtOyLnCjruYzrk5wg7Iud67OEKQoKT1VUPSQxCkNPUFk9JDIK" +
        "IyBodS1qYWNpbnRvIOuKlCAvdG1wIOyXkCDtj7TrjZTrpbwg66q7IOunjOuTpijsi6TssKggMjAyNi0xMi0xMDogIkZ1bmN0aW9u" +
        "IG5vdCBpbXBsZW1lbnRlZCIpIOKGkiDsk7gg7IiYIOyeiOuKlCDqs7PsnYQg7LCo66GA66GcCmZvciBkIGluICIkT1VUIiAvdG1w" +
        "L2htaXByb2JlIC9kZXYvc2htZW0vaG1pcHJvYmUgL3Zhci90bXAvaG1pcHJvYmU7IGRvCiAgWyAtbiAiJGQiIF0gfHwgY29udGlu" +
        "dWUKICBpZiBta2RpciAtcCAiJGQiIDI+L2Rldi9udWxsICYmIDogPiAiJGQvLnciIDI+L2Rldi9udWxsOyB0aGVuIE9VVD0kZDsg" +
        "cm0gLWYgIiRkLy53IjsgYnJlYWs7IGZpCiAgT1VUPQpkb25lClsgLW4gIiRPVVQiIF0gfHwgeyBlY2hvICLstpzroKUg7Y+0642U" +
        "66W8IOuquyDrp4zrk6YgKC90bXAsIC9kZXYvc2htZW0sIC92YXIvdG1wIOuqqOuRkCDsi6TtjKgpIjsgZXhpdCAxOyB9CmVjaG8g" +
        "Ik9VVERJUj0kT1VUIgojIOuqheugueydtCDrqYjstpTrqbQo7Iuk7LCoIDIwMjYtMTItMTA6IGh1LWphY2ludG8g7JeQ7IScIDEw" +
        "67aEIOuEmOqyjCDsnZHri7Ug7JeG7J2MKSDrqocg7LSIIOuSpCDrgYrripTri6QuIOycoOuLm+yXlCB0aW1lb3V0IOuqheugueyd" +
        "tCDsl4bri6QuCnRtbygpIHsKICBzPSQxOyBzaGlmdAogICIkQCIgJgogIHA9JCE7IHc9MAogIHdoaWxlIGtpbGwgLTAgJHAgMj4v" +
        "ZGV2L251bGw7IGRvCiAgICBpZiBbICR3IC1nZSAkcyBdOyB0aGVuIGtpbGwgLTkgJHAgMj4vZGV2L251bGw7IGVjaG8gIijsi5zq" +
        "sIQg7LSI6rO8ICR7c31zOiAkKikiOyByZXR1cm4gMTsgZmkKICAgIHNsZWVwIDE7IHc9JCgodysxKSkKICBkb25lCiAgd2FpdCAk" +
        "cAp9CgoKY2QgIiRPVVQiIHx8IGV4aXQgMQplY2hvICI9PSBobWktd2hvLXNlbmRzOiAkT1VUIgpkYXRlID4gaW5mby50eHQgMj4m" +
        "MQp1bmFtZSAtYSA+PiBpbmZvLnR4dCAyPiYxCmNhdCAvZXRjL3ZlcnNpb24qID4+IGluZm8udHh0IDI+L2Rldi9udWxsCgplY2hv" +
        "ICItLSDtlITroZzshLjsiqQiCnRtbyAzMCBwaWRpbiBhcmcgPiBwcy50eHQgMj4mMQp0bW8gMzAgcGlkaW4gPiB0aHJlYWRzLnR4" +
        "dCAyPiYxCgplY2hvICItLSDsnbTrpoQg7LGE64SQIgp7IGVjaG8gIiMgL2Rldi9uYW1lL2xvY2FsIjsgbHMgLWwgL2Rldi9uYW1l" +
        "L2xvY2FsOyBlY2hvICIjIC9kZXYvbmFtZS9nbG9iYWwiOyBscyAtbCAvZGV2L25hbWUvZ2xvYmFsOyB9ID4gbmFtZXMudHh0IDI+" +
        "JjEKCmVjaG8gIi0tIE1PU1QvRFNJwrdITUnCt+uCtOu5hCDtm4Trs7Qg7ZSE66Gc7IS47IqkIgojIOuqqOuToCDtlITroZzshLjs" +
        "iqTrpbwg67O07KeAIOyViuqzoCDsnbTrpoTsnLzroZwg7LaU66awIO2bhOuztOunjCjsoITsl5DripQg7KCE67aAIHBpZGluIG1l" +
        "bSDtlZjri6Qg66mI7LakKQpncmVwIC1pIC1FICdtb3N0fGRzaXxobWl8bmF2fGFwbnxuYnRjYXJ8a29tYml8aHVkfGNvbm5lY3Rp" +
        "dml0eXxtbS1pcG9kJyBwcy50eHQgPiBtb3N0LnR4dCAyPiYxCjogPiBkc2lfdXNlcnMudHh0CndoaWxlIHJlYWQgLXIgcGlkIHJl" +
        "c3Q7IGRvCiAgY2FzZSAiJHBpZCIgaW4gJyd8KlshMC05XSopIGNvbnRpbnVlIDs7IGVzYWMKICBlY2hvICIgICBwaWQgJHBpZCIK" +
        "ICB0bW8gOCBwaWRpbiAtcCAiJHBpZCIgbWVtID4gIm1lbV8kcGlkLnR4dCIgMj4mMQogIHRtbyA4IHBpZGluIC1wICIkcGlkIiBm" +
        "ZHMgPiAiZmRzXyRwaWQudHh0IiAyPiYxCiAgaWYgZ3JlcCAtaSAtRSAnZHNpX2NvbGlicnl8bGlic3lzX2RzaXxsaWJtb3N0JyAi" +
        "bWVtXyRwaWQudHh0IiA+IC9kZXYvbnVsbCAyPiYxOyB0aGVuCiAgICBlY2hvICIkcGlkICRyZXN0IiA+PiBkc2lfdXNlcnMudHh0" +
        "CiAgZmkKZG9uZSA8IG1vc3QudHh0CgplY2hvICItLSDrsJTsnbTrhIjrpqwg7JyE7LmYKOyVjOugpOynhCDqsr3roZzrp4w7IGZp" +
        "bmQg64qUIOyYpOuemCDqsbjrpqzqsbDrgpgg7JeG7J2MKSIKOiA+IC5wYXRocwpmb3IgZiBpbiAvb3B0L2htaS9iaW4vemlwcGVk" +
        "L0htaU1haW4zRCAvb3B0L2htaS9iaW4vSG1pTWFpbjNEIC9mcy9zZGEwL29wdC9obWkvSUQ1L2Jpbi96aXBwZWQvSG1pTWFpbjNE" +
        "IC9vcHQvc3lzL2Jpbi9tb3N0IFwKICAgICAgICAgL29wdC9zeXMvYmluL0RTWVNNT1NUU2VydmVyIC9vcHQvc3lzL2Jpbi9NT1NU" +
        "U3ViU3lzdGVtU2VydmVyIC9vcHQvbmF2L2Fzbi9iaW4vYXBubmF2ayAvb3B0L25hdi9lY2V1c2EvYmluL05hdmlnYXRpb25Qb3Np" +
        "dGlvbmluZyBcCiAgICAgICAgIC9vcHQvY2FyL2Jpbi9OQlRDYXJIVSAvbGliL2xpYnN5c19kc2lfY29saWJyeS5ncHAuc28uOCAv" +
        "b3B0L3N5cy9saWIvbGlic3lzX2RzaV9jb2xpYnJ5LmdwcC5zby44IC91c3IvbGliL2xpYnN5c19kc2lfY29saWJyeS5ncHAuc28u" +
        "ODsgZG8KICBbIC1mICIkZiIgXSAmJiBlY2hvICIkZiIgPj4gLnBhdGhzCmRvbmUKIyDtm4Trs7Qg7ZSE66Gc7IS47Iqk7J2YIOup" +
        "lOuqqOumrCDrp7Xsl5Ag64KY7JioIERTSS9NT1NUIOudvOydtOu4jOufrOumrCDqsr3roZzrj4QKZm9yIG0gaW4gbWVtXyoudHh0" +
        "OyBkbwogIFsgLWYgIiRtIiBdIHx8IGNvbnRpbnVlCiAgd2hpbGUgcmVhZCAtciB3MSB3MiB3MyB3NCB3NSB3NiByZXN0OyBkbwog" +
        "ICAgZm9yIHggaW4gJHcxICR3MiAkdzMgJHc0ICR3NSAkdzYgJHJlc3Q7IGRvCiAgICAgIGNhc2UgIiR4IiBpbiAvKmRzaSp8Lypt" +
        "b3N0KnwvKk1PU1QqKSBbIC1mICIkeCIgXSAmJiBlY2hvICIkeCIgPj4gLnBhdGhzIDs7IGVzYWMKICAgIGRvbmUKICBkb25lIDwg" +
        "IiRtIgpkb25lCjogPiBmaWxlcy50eHQKOiA+IHN1bXMudHh0CnNlZW49IiAiCndoaWxlIHJlYWQgLXIgZjsgZG8KICBjYXNlICIk" +
        "c2VlbiIgaW4gKiIgJGYgIiopIGNvbnRpbnVlIDs7IGVzYWMKICBzZWVuPSIkc2VlbiRmICIKICBscyAtbCAiJGYiID4+IGZpbGVz" +
        "LnR4dCAyPiYxCiAgdG1vIDIwIGNrc3VtICIkZiIgPj4gc3Vtcy50eHQgMj4vZGV2L251bGwKZG9uZSA8IC5wYXRocwoKaWYgWyAi" +
        "JENPUFkiID0gImNvcHkiIF07IHRoZW4KICBlY2hvICItLSDrsJTsnbTrhIjrpqwg67O17IKsIgogIG1rZGlyIC1wIGJpbgogIHdo" +
        "aWxlIHJlYWQgLXIgZjsgZG8KICAgIGNhc2UgIiRmIiBpbiAqL0htaU1haW4zRCp8KmxpYnN5c19kc2lfY29saWJyeSp8KkRTWVNN" +
        "T1NUKnwqTU9TVFN1YiopIGNwICIkZiIgYmluLyAyPi9kZXYvbnVsbCAmJiBlY2hvICLrs7Xsgqw6ICRmIiA7OyBlc2FjCiAgZG9u" +
        "ZSA8IC5wYXRocwpmaQpybSAtZiAucGF0aHMKCmNkIC8KZWNobyAiPT0g64GdOiDtj7TrjZQgJE9VVCAo7JWx7J2AIOyekOuPmeyc" +
        "vOuhnCDrqqjslYQg7Ji164uI64ukKSIKZWNobyAiRFNJIO2bhOuztCDtlITroZzshLjsiqQ6IgpjYXQgIiRPVVQvZHNpX3VzZXJz" +
        "LnR4dCIK";
}
