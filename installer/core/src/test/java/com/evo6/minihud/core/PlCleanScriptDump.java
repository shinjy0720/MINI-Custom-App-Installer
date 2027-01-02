package com.evo6.minihud.core;

/** plclean.sh(헤드유닛 스크립트)를 그대로 내보낸다 — tools/qa/pl-clean-test.sh 가 임시 폴더에서 실제로 돌려 본다. */
public final class PlCleanScriptDump {
    public static void main(String[] a) throws Exception {
        System.out.write(PlCleanEngine.SCRIPT.getBytes("UTF-8"));
        System.out.flush();
    }
}
