# dynamic-address-audit

These suites validate the original workspace/Dock/capsule/title/widget paths they
explicitly exercise. They do **not** prove all current OS4 launcher entries or
all newly added folder features. A runtime-derived address still needs its
consumer/control-flow/ABI/lifetime contract proved.

The audit is a three-legged A/B:

| leg | script | asserts |
|---|---|---|
| static address derivation | `verify.py` | each `needle`/`xref` walk lands on a named body, and the decode of the immediate/branch it feeds is right |
| real production binders | `verify_bindings.py` | the resolver functions in the shipped `home_*.cpp` return the addresses the static walk predicts |
| host geometry | `verify_geometry.py` | the geometry entry points reject an unresolved field set instead of computing on garbage |

`verify.py` and `verify_bindings.py` are **baseline-sensitive**: run against the
pre-change sources they must fail, against the working tree they must pass.
`verify_geometry.py` is not - it is a pure gate.

## Running

From this directory, point the two resolver checks at the source tree.

```sh
python -X utf8 verify.py ../..
python -X utf8 verify_bindings.py ../..
python -X utf8 verify_geometry.py
```

The resolver checks still require external launcher 7722 fixtures
(`launcher-7722-libapp.so` and `launcher-7722-mini.elf`) at the path set by
`R` in each script. Other launcher suites reuse the harness in
`verify_bindings.py`.

The geometry check uses a local Zig installation under
`runtime/zig-windows-x86_64-0.13.0/` and writes to `geometry/`.
