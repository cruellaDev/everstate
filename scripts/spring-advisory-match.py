#!/usr/bin/env python3
# Usage: spring-advisory-match.py <spring.io page-data.json> <server/gradle.lockfile>
# page-data: https://spring.io/page-data/security/page-data.json (official site data behind /security, all entries).
# Match every spring.io advisory (official page-data, all entries) against artifacts/versions in the server lockfile.
import json,sys,re
d=json.load(open(sys.argv[1])); lock=sys.argv[2]
deps={}
for l in open(lock):
    m=re.match(r'([^:#]+):([^:]+):([^=]+)=(.*)',l.strip())
    if m and ('runtimeClasspath' in m.group(4) or 'productionRuntimeClasspath' in m.group(4)): deps[m.group(1)+":"+m.group(2)]=m.group(3)
def v(s): return tuple(int(x) if x.isdigit() else 0 for x in re.split(r'[.\-]',s)[:4])
nodes=d['result']['data']['cves']['nodes']; hits=[]; parse_fail=[]; considered=0
spring_deps={k:x for k,x in deps.items() if k.split(':')[0].startswith(('org.springframework','io.micrometer','io.projectreactor'))}
for n in nodes:
    f=n['fields']
    try: a=json.loads(f.get('affected') or '{}')
    except Exception: parse_fail.append(f['slug']); continue
    arts=a.get('artifacts') or []
    if not arts: parse_fail.append(f['slug']); continue
    for art in arts:
        if art in deps:
            considered+=1; ver=deps[art]
            for r in a.get('versions',[]):
                lo=r.get('introduced','0'); hi=r.get('last-affected') or r.get('fixed')
                inc = 'last-affected' in r
                if hi and v(lo)<=v(ver) and (v(ver)<=v(hi) if inc else v(ver)<v(hi)):
                    hits.append((f['slug'],f['severity'],art,ver,r))
print("advisories total",len(nodes),"| no structured artifacts:",len(parse_fail),"| advisory/artifact pairs in graph:",considered)
print("spring-family runtime deps:",len(spring_deps)); [print("  ",k,x) for k,x in sorted(spring_deps.items())]
print("HITS:",len(hits)); [print("  ",h) for h in hits]
print("unstructured slugs:",parse_fail[:60])
