#!/bin/bash
# note.sh file [title]: publish a text file as annotations (3 KB pieces, 10 at most per step)
python3 - "$1" "${2:-log}" <<'P'
import sys
s=open(sys.argv[1],errors='replace').read(); n=3500
for i in range(0,min(len(s),n*10),n):
    print(f"::warning title={sys.argv[2]}-{i//n}::"+s[i:i+n].replace('%','%25').replace('\r','').replace('\n','%0A'))
P
