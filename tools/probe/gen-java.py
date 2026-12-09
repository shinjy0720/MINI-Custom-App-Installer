#!/usr/bin/env python3
"""tools/probe/hmi-who-sends.sh → installer core 의 HmiProbeScript.java (Base64 상수). 스크립트를 고치면 다시 실행."""
import base64, os, textwrap
here = os.path.dirname(os.path.abspath(__file__))
src = open(os.path.join(here, 'hmi-who-sends.sh'), 'rb').read()
b = base64.b64encode(src).decode()
parts = textwrap.wrap(b, 100)
body = ' +\n'.join('        "%s"' % p for p in parts)
java = f"""package com.evo6.minihud.core;

/** tools/probe/hmi-who-sends.sh 의 내용(Base64). 생성: python3 tools/probe/gen-java.py — 직접 고치지 말 것. */
final class HmiProbeScript {{
    private HmiProbeScript() {{}}
    static final String B64 =
{body};
}}
"""
out = os.path.join(here, '..', '..', 'installer', 'core', 'src', 'main', 'java', 'com', 'evo6', 'minihud', 'core', 'HmiProbeScript.java')
open(out, 'w', encoding='utf-8').write(java)
print('wrote', os.path.normpath(out), len(src), 'bytes')
