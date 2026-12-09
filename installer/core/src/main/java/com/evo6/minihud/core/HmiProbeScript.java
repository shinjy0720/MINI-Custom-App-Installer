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
        "Ik9VVERJUj0kT1VUIgpjZCAiJE9VVCIgfHwgZXhpdCAxCmVjaG8gIj09IGhtaS13aG8tc2VuZHM6ICRPVVQiCmRhdGUgPiBpbmZv" +
        "LnR4dCAyPiYxCnVuYW1lIC1hID4+IGluZm8udHh0IDI+JjEKY2F0IC9ldGMvdmVyc2lvbiogPj4gaW5mby50eHQgMj4vZGV2L251" +
        "bGwKCmVjaG8gIi0tIO2UhOuhnOyEuOyKpCIKcGlkaW4gYXJnID4gcHMudHh0IDI+JjEKcGlkaW4gPiB0aHJlYWRzLnR4dCAyPiYx" +
        "CgplY2hvICItLSDsnbTrpoQg7LGE64SQIgp7IGVjaG8gIiMgL2Rldi9uYW1lL2xvY2FsIjsgbHMgLWwgL2Rldi9uYW1lL2xvY2Fs" +
        "OyBlY2hvICIjIC9kZXYvbmFtZS9nbG9iYWwiOyBscyAtbCAvZGV2L25hbWUvZ2xvYmFsOyB9ID4gbmFtZXMudHh0IDI+JjEKCmVj" +
        "aG8gIi0tIE1PU1QvRFNJIOq0gOugqCDtlITroZzshLjsiqQiCmdyZXAgLWkgLUUgJ21vc3R8ZHNpfEhtaU1haW58bmF2fGFwbnxO" +
        "QlRDYXInIHBzLnR4dCA+IG1vc3QudHh0IDI+JjEgICMgTU9TVC9EU0kgKyBITUkgKyDrgrTruYQg7ZuE67O0CgplY2hvICItLSBE" +
        "U0kg65287J2067iM65+s66as66W8IOyYrOumsCDtlITroZzshLjsiqQg7LC+64qUIOykkSAoMX4y67aEKSIKOiA+IGRzaV91c2Vy" +
        "cy50eHQKIyBwaWRpbiBhcmcg7J2YIOyyqyDsubjsnbQgcGlkCiMg7Jyg64ub7JeQIGF3ay9iYXNlbmFtZSDsnbQg7JeG7J2MKOyL" +
        "pOywqCAyMDI2LTEyLTEwKSDihpIga3NoIHJlYWQg66GcCndoaWxlIHJlYWQgLXIgcGlkIHJlc3Q7IGRvCiAgY2FzZSAiJHBpZCIg" +
        "aW4gJyd8KlshMC05XSopIGNvbnRpbnVlIDs7IGVzYWMKICBwaWRpbiAtcCAiJHBpZCIgbWVtID4gLm1lbSAyPi9kZXYvbnVsbCB8" +
        "fCBjb250aW51ZQogIGlmIGdyZXAgLWkgLUUgJ2RzaV9jb2xpYnJ5fGxpYnN5c19kc2l8bGlibW9zdCcgLm1lbSA+IC9kZXYvbnVs" +
        "bCAyPiYxOyB0aGVuCiAgICBlY2hvICIkcGlkICRyZXN0IiA+PiBkc2lfdXNlcnMudHh0CiAgICBjcCAubWVtICJtZW1fJHBpZC50" +
        "eHQiCiAgICBwaWRpbiAtcCAiJHBpZCIgZmRzID4gImZkc18kcGlkLnR4dCIgMj4mMQogIGZpCmRvbmUgPCBwcy50eHQKcm0gLWYg" +
        "Lm1lbQojIE1PU1Qg7J2066aEIO2UhOuhnOyEuOyKpOuKlCDsnITsl5Ag7JeG7Ja064+EIOyXsOqysOydhCDrlLDroZwg64Ko6rmA" +
        "CndoaWxlIHJlYWQgLXIgcGlkIHJlc3Q7IGRvCiAgY2FzZSAiJHBpZCIgaW4gJyd8KlshMC05XSopIGNvbnRpbnVlIDs7IGVzYWMK" +
        "ICBbIC1mICJmZHNfJHBpZC50eHQiIF0gfHwgcGlkaW4gLXAgIiRwaWQiIGZkcyA+ICJmZHNfJHBpZC50eHQiIDI+JjEKICBbIC1m" +
        "ICJtZW1fJHBpZC50eHQiIF0gfHwgcGlkaW4gLXAgIiRwaWQiIG1lbSA+ICJtZW1fJHBpZC50eHQiIDI+JjEKZG9uZSA8IG1vc3Qu" +
        "dHh0CgplY2hvICItLSDrsJTsnbTrhIjrpqwg7JyE7LmYIgo6ID4gZmlsZXMudHh0CmZvciBkIGluIC9vcHQgL3VzciAvbGliIC9w" +
        "cm9jL2Jvb3Q7IGRvICAjIC9tbnQg64qUIOuCtOu5hCBEQuqwgCDsu6TshJwg67qMCiAgWyAtZCAiJGQiIF0gfHwgY29udGludWUK" +
        "ICBmaW5kICIkZCIgXCggLW5hbWUgJ0htaU1haW4zRConIC1vIC1uYW1lICdsaWJzeXNfZHNpX2NvbGlicnkqJyAtbyAtbmFtZSAn" +
        "KkRTWVNNT1NUKicgLW8gLW5hbWUgJypNT1NUU3ViKicgXAogICAgICAgICAgICAgIC1vIC1pbmFtZSAnKm5hdmkqY29yZSonIC1v" +
        "IC1pbmFtZSAnbmF2Y29yZSonIC1vIC1pbmFtZSAnKk5hdmlTZXJ2ZXIqJyAtbyAtaW5hbWUgJ2xpYm5hdionIFwpIFwKICAgICAg" +
        "IC10eXBlIGYgMj4vZGV2L251bGwKZG9uZSA+IC5wYXRocwojIGZpbmQg6rCAIOyXhuqxsOuCmCDrqrsg7LC+7J2EIOuVjOulvCDs" +
        "nITtlbQg7JWM66Ck7KeEIOychOy5mOuPhCDsp4HsoJEg7ZmV7J24CmZvciBmIGluIC9vcHQvaG1pL2Jpbi96aXBwZWQvSG1pTWFp" +
        "bjNEIC9vcHQvaG1pL2Jpbi9IbWlNYWluM0QgL29wdC9zeXMvYmluL21vc3QgL29wdC9zeXMvYmluL0RTWVNNT1NUU2VydmVyIC9v" +
        "cHQvbmF2L2Fzbi9iaW4vYXBubmF2ayAvb3B0L25hdi9lY2V1c2EvYmluL05hdmlnYXRpb25Qb3NpdGlvbmluZyAvb3B0L2Nhci9i" +
        "aW4vTkJUQ2FySFUgL2xpYi9saWJzeXNfZHNpX2NvbGlicnkuZ3BwLnNvLjggL29wdC9zeXMvbGliL2xpYnN5c19kc2lfY29saWJy" +
        "eS5ncHAuc28uOCAvdXNyL2xpYi9saWJzeXNfZHNpX2NvbGlicnkuZ3BwLnNvLjg7IGRvCiAgWyAtZiAiJGYiIF0gJiYgZWNobyAi" +
        "JGYiID4+IC5wYXRocwpkb25lCndoaWxlIHJlYWQgLXIgZjsgZG8gbHMgLWwgIiRmIjsgZG9uZSA8IC5wYXRocyA+PiBmaWxlcy50" +
        "eHQgMj4mMQo6ID4gc3Vtcy50eHQKd2hpbGUgcmVhZCAtciBmOyBkbwogIChja3N1bSAiJGYiIHx8IG1kNXN1bSAiJGYiIHx8IHNo" +
        "YTI1NnN1bSAiJGYiKSA+PiBzdW1zLnR4dCAyPi9kZXYvbnVsbApkb25lIDwgLnBhdGhzCgppZiBbICIkQ09QWSIgPSAiY29weSIg" +
        "XTsgdGhlbgogIGVjaG8gIi0tIOuwlOydtOuEiOumrCDrs7XsgqwiCiAgbWtkaXIgLXAgYmluCiAgd2hpbGUgcmVhZCAtciBmOyBk" +
        "bwogICAgY2FzZSAiJGYiIGluICovSG1pTWFpbjNEKnwqbGlic3lzX2RzaV9jb2xpYnJ5KnwqRFNZU01PU1QqfCpNT1NUU3ViKikg" +
        "Y3AgIiRmIiBiaW4vIDI+L2Rldi9udWxsICYmIGVjaG8gIuuzteyCrDogJGYiIDs7IGVzYWMKICBkb25lIDwgLnBhdGhzCmZpCnJt" +
        "IC1mIC5wYXRocwoKY2QgLwplY2hvICI9PSDrgZ06IO2PtOuNlCAkT1VUICjslbHsnYAg7J6Q64+Z7Jy866GcIOuqqOyVhCDsmLXr" +
        "i4jri6QpIgplY2hvICJEU0kg7ZuE67O0IO2UhOuhnOyEuOyKpDoiCmNhdCAiJE9VVC9kc2lfdXNlcnMudHh0Igo=";
}
