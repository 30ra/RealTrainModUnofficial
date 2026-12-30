# RTMU Async Rail / RTMU Optimization — Copyright and attribution

Original component notice. This fork integrates Async Rail into RTMU. See CHANGES.md.


Copyright (c) 2026 RTMU Optimization contributors.

This add-on is distributed under the GNU Lesser General Public License,
version 3 only (SPDX: LGPL-3.0-only). See LICENSE (LGPL v3) and COPYING
(GPL v3).

## RealTrainModUnofficial (RTMU)

Copyright (c) 2026 325-Sunnygo and the respective upstream contributors.

This add-on incorporates and adapts parts of the RTMU 1.1.0 rendering
implementation. The relevant upstream license is LGPL v3. The source
comparison baseline is commit
6ec1bd8f73c397ea415e8216a89e33a9219645b0.

Upstream project:
https://github.com/325-Sunnygo/RealTrainModUnofficial

Upstream license:
https://github.com/325-Sunnygo/RealTrainModUnofficial/blob/6ec1bd8f73c397ea415e8216a89e33a9219645b0/LICENSE

See CHANGES.md and notices in the affected source files for the adapted
code and its changes. RTMU's upstream README credits RealTrainMod /
NGTLib (ngt5479), KaizPatchX ((c) Kaiz_JP and other authors 2021),
AppleExtended ((c) Applepie and other authors 2026), fixRTM
((c) anatawa12 and other authors 2020), SignalControllerMod (masa300),
the E257 pack (fuyuzero) and the OpenJDK Nashorn contributors. These
credits acknowledge upstream provenance and do not imply that the listed
projects' assets are redistributed here.

## Model pack compatibility

Patterns.java recognizes SHA-256 fingerprints of certain third-party
scripts and reuses their observed boolean results or skips verified empty
dynamic functions. Script bodies, models, textures and the original
pack archives are not distributed with this add-on.

The recognized packs are credited as follows:

- BarusPlatform v1.0 — Baru, (c) 2017–2024 Baru. Its package README
  contains its own usage conditions. The stated RTM-family usage scope
  and request to contact the author for unlisted uses should be respected.
  Compatibility in RTMU 1.1.0 has not been separately confirmed by Baru.
- 600VsRailPack2 — meitetsu600V / Minato Car Corp. The pack identifies
  its applicable terms as category A. It remains subject to its own
  license: https://minatocc.com/archives/650
- Advanced Rails — Hongmen Technology Group / contributors, CC BY 3.0.
  https://github.com/Hongmen-Technology-Industries/AdvancedRails
  https://creativecommons.org/licenses/by/3.0/

Pack authors retain their rights. The original packs should be acquired
from their respective distribution channels and used in accordance
with their own terms.

## External dependencies

Minecraft, NeoForge, SpongePowered Mixin, RTMU and its dependencies,
JOML, LWJGL and any third-party packs are external dependencies and
remain subject to their respective licenses. This add-on ships no
dependency JARs. Test-time API stubs are included as add-on test sources,
not as implementations or binaries of the original projects.

This is an unofficial RTMU add-on.
