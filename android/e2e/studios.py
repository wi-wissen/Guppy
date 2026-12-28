#!/usr/bin/env python3
import os,pathlib,sys
here = pathlib.Path(__file__).parent
os.execv(sys.executable, [sys.executable, str(here / "pictures.py"), "procraft"])
