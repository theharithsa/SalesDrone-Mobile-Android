# Artwork notices

The SalesDrone mark in the Android app and launcher comes from the parent SalesDrone project. The callback illustration adapts the phone artwork from SalesDrone for iOS. The welcome screen uses the parent project’s “One lead, many conversations” illustration. [Original illustration](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/assets/salesdrone-guide-illustrations/01-one-lead-many-conversations.png)

The Google sign-in mark comes from Google’s Android branding kit. [Google Identity branding guidelines](https://developers.google.com/identity/branding-guidelines)

The Play feature graphic uses the parent project’s AI-generated “One lead, many conversations” illustration. Its Play asset declaration identifies that artwork. The fourteen phone and tablet screenshots capture the running Android app with fictional CRM records. [Illustration provenance](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/assets/salesdrone-guide-illustrations/QA.md)

## Lead avatars

SalesDrone uses 25 original faceless vector icons, drawn specifically for this project. The Android app uses the [Firebase Storage catalog](https://firebasestorage.googleapis.com/v0/b/sales-drone-avinya.firebasestorage.app/o/public%2Flead-avatars%2Fv1%2Fcatalog.json?alt=media&token=22927d75-1e6a-4e89-a3c4-6c08245b13d3) and downloads the individual transparent PNGs over HTTPS. [The pinned manifest](../mobile/src/main/res/raw/lead_avatar_catalog.json) contains IDs, accessible names, links and SHA-256 digests. A small bundled sheet provides offline previews. The icon is decorative and never identifies an actual person. Google account photos are separate.

The versioned lead API owns the optional choice. Edit support requires an explicit nullable `avatarId` in the detail response and permission to edit an active lead. See the [web and API](lead-avatars/Web-and-backend-prompt.md) and [iOS](lead-avatars/iOS-prompt.md) integration prompts and the [cross-platform fixtures](lead-avatars/fixtures.json). The original [vector source](../design/android/lead-avatars/draw.mjs) uses no third-party graphics.

## Existing artwork licences

The following notices apply to the SalesDrone assets.

[SalesDrone brand mark](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/public/brand/salesdrone-mark.png) · [iOS callback artwork](https://github.com/theharithsa/SalesDrone-Mobile-iOS/blob/c0310c11d017eb2284fa365ed709ece21db1aa03/design/ios/artwork/phone-day.svg)

MIT License

Copyright (c) 2026 Avinya Enterprises

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

MIT License

Copyright (c) 2026 Vishruth Harithsa

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

The About screen uses the parent project’s “The story behind each row” illustration. Interface fonts are packaged in Android font resources. Their SIL Open Font Licenses are included under [font licenses](../mobile/src/main/assets/font-licenses/).
