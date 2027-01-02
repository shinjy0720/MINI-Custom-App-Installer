package com.evo6.minihud.core;

/** clean.sh(헤드유닛 스크립트)를 그대로 내보낸다 — tools/qa/aa-clean-test.sh 가 임시 폴더에서 실제로 돌려 본다. */
public final class AaCleanScriptDump {
    public static void main(String[] a) throws Exception {
        System.out.write(AaCleanEngine.SCRIPT.getBytes("UTF-8"));
        System.out.flush();
    }
}
