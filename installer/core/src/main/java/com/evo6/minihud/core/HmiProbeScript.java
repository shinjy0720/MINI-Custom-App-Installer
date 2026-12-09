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
        "j7TrjZQg6riw67O4IC90bXAvaG1pcHJvYmUgKFJBTSwg7J6s67aA7YyF7ZWY66m0IOyCrOudvOynkCkuIFVTQuqwgCDqvYLtmIAg" +
        "7J6I7Jy866m0IC9mcy91c2IwL2htaXByb2JlIOuTsS4KIyAgICAgICAgICBjb3B5IOulvCDrtpnsnbTrqbQg67aE7ISd7JqpIOuw" +
        "lOydtOuEiOumrChIbWlNYWluM0QsIGxpYnN5c19kc2lfY29saWJyeSosIOuCtOu5hCDtm4Trs7Qp64+EIOuzteyCrCjsiJjsi60g" +
        "TUIsIOqzteqwhCDtmZXsnbgpLgojICAg6rKw6rO8OiAgPOy2nOugpe2PtOuNlD4udGFyICh0YXIg6rCAIOyXhuycvOuptCDtj7Tr" +
        "jZQg6re464yA66GcKSDihpIgUEProZwg6rCA7KC47JmAIOq3uOuMgOuhnCDsoITri6wuCiMKIyDsiJjsp5HtlZjripQg6rKDCiMg" +
        "ICBwcy50eHQgICAgICAgICAg66qo65OgIO2UhOuhnOyEuOyKpCArIOyLpO2WiSDsnbjsnpAgKHBpZGluIGFyZykKIyAgIHRocmVh" +
        "ZHMudHh0ICAgICDtlITroZzshLjsiqQv7Iqk66CI65OcIOyDge2DnCAocGlkaW4pCiMgICBuYW1lcy50eHQgICAgICAg7J2066aE" +
        "IOu2meydgCDssYTrhJAgKC9kZXYvbmFtZS9sb2NhbCwgZ2xvYmFsKSDigJQgRFNJIOyEnOuyhCDsnbTrpoQg7ZmV7J24CiMgICBk" +
        "c2lfdXNlcnMudHh0ICAgbGlic3lzX2RzaV9jb2xpYnJ5IOulvCDsmKzrprAg7ZSE66Gc7IS47IqkIOuqqeuhnSg9IE1PU1Qg7ISc" +
        "67KE7JmAIERTSeuhnCDrp5DtlZjripQg7ZuE67O0KQojICAgbWVtXzxwaWQ+LnR4dCAgIOq3uCDtm4Trs7Trk6TsnZgg66mU66qo" +
        "66asIOuntSjsmKzrprAg65287J2067iM65+s66asIOyghOyytCkKIyAgIGZkc188cGlkPi50eHQgICDqt7gg7ZuE67O065Ok7J2Y" +
        "IOyXsOqysChmZC/ssYTrhJApIOKAlCDriITqsIAgTU9TVCDshJzrsoTsl5Ag67aZ7Ja0IOyeiOuKlOyngAojICAgbW9zdC50eHQg" +
        "ICAgICAgIE1PU1Qg6rSA66CoIO2UhOuhnOyEuOyKpCjsnbTrpoTsl5AgbW9zdC9kc2kpCiMgICBmaWxlcy50eHQgICAgICAgSG1p" +
        "TWFpbjNEwrdEU0kg65287J2067iM65+s66aswrfrgrTruYQg67CU7J2064SI66asIOychOy5mOyZgCDtgazquLAKIyAgIHN1bXMu" +
        "dHh0ICAgICAgICDqt7gg7YyM7J2865Ok7J2YIO2VtOyLnCjruYzrk5wg7Iud67OEKQoKT1VUPSR7MTotL3RtcC9obWlwcm9iZX0K" +
        "Q09QWT0kMgpta2RpciAtcCAiJE9VVCIgfHwgeyBlY2hvICLstpzroKUg7Y+0642U66W8IOuquyDrp4zrk6Y6ICRPVVQiOyBleGl0" +
        "IDE7IH0KY2QgIiRPVVQiIHx8IGV4aXQgMQplY2hvICI9PSBobWktd2hvLXNlbmRzOiAkT1VUIgpkYXRlID4gaW5mby50eHQgMj4m" +
        "MQp1bmFtZSAtYSA+PiBpbmZvLnR4dCAyPiYxCmNhdCAvZXRjL3ZlcnNpb24qID4+IGluZm8udHh0IDI+L2Rldi9udWxsCgplY2hv" +
        "ICItLSDtlITroZzshLjsiqQiCnBpZGluIGFyZyA+IHBzLnR4dCAyPiYxCnBpZGluID4gdGhyZWFkcy50eHQgMj4mMQoKZWNobyAi" +
        "LS0g7J2066aEIOyxhOuEkCIKeyBlY2hvICIjIC9kZXYvbmFtZS9sb2NhbCI7IGxzIC1sIC9kZXYvbmFtZS9sb2NhbDsgZWNobyAi" +
        "IyAvZGV2L25hbWUvZ2xvYmFsIjsgbHMgLWwgL2Rldi9uYW1lL2dsb2JhbDsgfSA+IG5hbWVzLnR4dCAyPiYxCgplY2hvICItLSBN" +
        "T1NUL0RTSSDqtIDroKgg7ZSE66Gc7IS47IqkIgpncmVwIC1pIC1FICdtb3N0fGRzaScgcHMudHh0ID4gbW9zdC50eHQgMj4mMQoK" +
        "ZWNobyAiLS0gRFNJIOudvOydtOu4jOufrOumrOulvCDsmKzrprAg7ZSE66Gc7IS47IqkIOywvuuKlCDspJEgKDF+Muu2hCkiCjog" +
        "PiBkc2lfdXNlcnMudHh0CiMgcGlkaW4gYXJnIOydmCDssqsg7Lm47J20IHBpZApmb3IgcGlkIGluICQoYXdrICdOUj4xICYmICQx" +
        "IH4gL15bMC05XSskLyB7cHJpbnQgJDF9JyBwcy50eHQpOyBkbwogIHBpZGluIC1wICIkcGlkIiBtZW0gPiAvdG1wLy5obWlwcm9i" +
        "ZV9tZW0gMj4vZGV2L251bGwgfHwgY29udGludWUKICBpZiBncmVwIC1pIC1FICdkc2lfY29saWJyeXxsaWJzeXNfZHNpfGxpYm1v" +
        "c3R8bW9zdCcgL3RtcC8uaG1pcHJvYmVfbWVtID4gL2Rldi9udWxsIDI+JjE7IHRoZW4KICAgIG5hbWU9JChncmVwIC1FICJeICok" +
        "cGlkICIgcHMudHh0IHwgaGVhZCAtMSkKICAgIGVjaG8gIiRuYW1lIiA+PiBkc2lfdXNlcnMudHh0CiAgICBjcCAvdG1wLy5obWlw" +
        "cm9iZV9tZW0gIm1lbV8kcGlkLnR4dCIKICAgIHBpZGluIC1wICIkcGlkIiBmZHMgPiAiZmRzXyRwaWQudHh0IiAyPiYxCiAgZmkK" +
        "ZG9uZQpybSAtZiAvdG1wLy5obWlwcm9iZV9tZW0KIyBNT1NUIOydtOumhCDtlITroZzshLjsiqTripQg7JyE7JeQIOyXhuyWtOuP" +
        "hCDsl7DqsrDsnYQg65Sw66GcIOuCqOq5gApmb3IgcGlkIGluICQoYXdrICd7cHJpbnQgJDF9JyBtb3N0LnR4dCk7IGRvCiAgY2Fz" +
        "ZSAiJHBpZCIgaW4gKlshMC05XSp8JycpIGNvbnRpbnVlIDs7IGVzYWMKICBbIC1mICJmZHNfJHBpZC50eHQiIF0gfHwgcGlkaW4g" +
        "LXAgIiRwaWQiIGZkcyA+ICJmZHNfJHBpZC50eHQiIDI+JjEKZG9uZQoKZWNobyAiLS0g67CU7J2064SI66asIOychOy5mCIKOiA+" +
        "IGZpbGVzLnR4dApmb3IgZCBpbiAvb3B0IC91c3IgL2xpYiAvcHJvYy9ib290OyBkbyAgIyAvbW50IOuKlCDrgrTruYQgRELqsIAg" +
        "7Luk7IScIOu6jAogIFsgLWQgIiRkIiBdIHx8IGNvbnRpbnVlCiAgZmluZCAiJGQiIFwoIC1uYW1lICdIbWlNYWluM0QqJyAtbyAt" +
        "bmFtZSAnbGlic3lzX2RzaV9jb2xpYnJ5KicgLW8gLW5hbWUgJypEU1lTTU9TVConIC1vIC1uYW1lICcqTU9TVFN1YionIFwKICAg" +
        "ICAgICAgICAgICAtbyAtaW5hbWUgJypuYXZpKmNvcmUqJyAtbyAtaW5hbWUgJ25hdmNvcmUqJyAtbyAtaW5hbWUgJypOYXZpU2Vy" +
        "dmVyKicgLW8gLWluYW1lICdsaWJuYXYqJyBcKSBcCiAgICAgICAtdHlwZSBmIDI+L2Rldi9udWxsCmRvbmUgfCBzb3J0IC11ID4g" +
        "LnBhdGhzCndoaWxlIHJlYWQgLXIgZjsgZG8gbHMgLWwgIiRmIjsgZG9uZSA8IC5wYXRocyA+PiBmaWxlcy50eHQgMj4mMQo6ID4g" +
        "c3Vtcy50eHQKd2hpbGUgcmVhZCAtciBmOyBkbwogIHM9JCggKHNoYTI1NnN1bSAiJGYiIHx8IG1kNXN1bSAiJGYiIHx8IGNrc3Vt" +
        "ICIkZiIpIDI+L2Rldi9udWxsIHwgaGVhZCAtMSkKICBlY2hvICIkcyAgJGYiID4+IHN1bXMudHh0CmRvbmUgPCAucGF0aHMKCmlm" +
        "IFsgIiRDT1BZIiA9ICJjb3B5IiBdOyB0aGVuCiAgZWNobyAiLS0g67CU7J2064SI66asIOuzteyCrCIKICBta2RpciAtcCBiaW4K" +
        "ICB3aGlsZSByZWFkIC1yIGY7IGRvCiAgICBjYXNlICIkZiIgaW4gKi9IbWlNYWluM0QqfCpsaWJzeXNfZHNpX2NvbGlicnkqfCpE" +
        "U1lTTU9TVCp8Kk1PU1RTdWIqKSBjcCAiJGYiIGJpbi8gMj4vZGV2L251bGwgJiYgZWNobyAi67O17IKsOiAkZiIgOzsgZXNhYwog" +
        "IGRvbmUgPCAucGF0aHMKZmkKcm0gLWYgLnBhdGhzCgpjZCAuLgpiYXNlPSQoYmFzZW5hbWUgIiRPVVQiKQppZiB0YXIgLWNmICIk" +
        "YmFzZS50YXIiICIkYmFzZSIgMj4vZGV2L251bGw7IHRoZW4KICBlY2hvICI9PSDrgZ06ICQoZGlybmFtZSAiJE9VVCIpLyRiYXNl" +
        "LnRhciDrpbwgUEProZwg6rCA7KC47JmAIOyjvOyEuOyalCIKZWxzZQogIGVjaG8gIj09IOuBnTog7Y+0642UICRPVVQg66W8IO2G" +
        "teynuOuhnCBQQ+uhnCDqsIDsoLjsmYAg7KO87IS47JqUICh0YXIg7JeG7J2MKSIKZmkKZWNobyAiRFNJIO2bhOuztCDtlITroZzs" +
        "hLjsiqQ6IgpjYXQgIiRPVVQvZHNpX3VzZXJzLnR4dCIK";
}
