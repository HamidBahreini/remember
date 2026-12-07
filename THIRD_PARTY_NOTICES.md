# Third-party notices

Remember uses code and pictures made by other people. This file lists them and their licenses.

Rule (CLAUDE.md rule 6): code that is ported or copied into this project must have a permissive license
(MIT, BSD, Apache-2.0), and its license text goes into this file. No GPL or AGPL code (for example Anki or
AnkiDroid) is copied into the project.

## 1. Code ported or copied into this repository

### py-fsrs (the FSRS-6 scheduler)

- **What:** `srs/src/main/kotlin/io/github/hamidbahreini/remember/srs/Fsrs6Scheduler.kt`, `Fsrs6Config.kt` (the scheduling logic,
  the default parameters and their bounds) are a Kotlin port of py-fsrs 6.3.3.
- **Source:** <https://github.com/open-spaced-repetition/py-fsrs>
- **Also used, not copied:** py-fsrs itself is installed in a local Python environment
  (`tools/fsrs-golden/`) to produce the test vectors in `srs/src/test/resources/fsrs6-golden.json`.
- **License:** MIT

```text
MIT License

Copyright (c) 2022 Open Spaced Repetition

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
```

## 2. Libraries that ship inside the app

The release app contains 171 library artifacts. 162 of them are published under the **Apache License,
Version 2.0**; one is under the **BSD 3-Clause License** (Protocol Buffers), one under the **BSD 2-Clause
License** (commonmark-java), and seven are Google Play services, under Google's own terms (all three below).
This comes from each library's own published metadata (its POM file), checked on 2026-12-07.

| Libraries | From |
|---|---|
| AndroidX (`androidx.*`): Jetpack Compose, Material 3 and its icons, Navigation, Lifecycle, Activity, Core, Room, SQLite, WebKit, DataStore, Hilt extensions and their helpers | The Android Open Source Project |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization, JetBrains annotations | JetBrains and contributors |
| Dagger and Hilt (`com.google.dagger`) | The Dagger Authors |
| `javax.inject`, `jakarta.inject`, JSpecify, JSR-305 annotations, Guava `listenablefuture` | their respective authors |
| OkHttp and Okio (`com.squareup.*`): the connections to Google Drive and the Gemini API | Square, Inc. and contributors |

License text: <https://www.apache.org/licenses/LICENSE-2.0>

### Protocol Buffers (inside AndroidX DataStore)

- **What:** `androidx.datastore:datastore-preferences-external-protobuf`, a copy of Google's Protocol Buffers
  (Java lite runtime) that DataStore uses to store the settings file. It is a library dependency; none of its
  code is copied into this repository.
- **Source:** <https://github.com/protocolbuffers/protobuf>
- **License:** BSD 3-Clause

```text
Copyright 2008 Google Inc.  All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

    * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
    * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

Code generated by the Protocol Buffer compiler is owned by the owner
of the input file used when generating it.  This code is not
standalone and requires a support library to be linked with it.  This
support library is itself covered by the above license.
```

### commonmark-java (Ask AI's answers)

- **What:** `org.commonmark:commonmark`, which reads the Markdown of Ask AI's answers. It is a library
  dependency; none of its code is copied into this repository. It has no dependencies of its own.
- **Source:** <https://github.com/commonmark/commonmark-java>
- **License:** BSD 2-Clause. The text below is the one inside the library's own file (`META-INF/LICENSE.txt`).

```text
Copyright (c) 2015, Atlassian Pty Ltd
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

* Redistributions of source code must retain the above copyright notice, this
  list of conditions and the following disclaimer.

* Redistributions in binary form must reproduce the above copyright notice,
  this list of conditions and the following disclaimer in the documentation
  and/or other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

### Google Play services (signing in for Google Drive)

- **What:** `com.google.android.gms`: `play-services-auth` and the six artifacts it brings (`auth-base`,
  `auth-api-phone`, `base`, `basement`, `fido`, `tasks`). They let the app ask for access to its own Drive
  folder (SPEC §9.1). They are library dependencies; none of their code is copied into this repository.
- **License:** not open source. Their POM files name the **Android Software Development Kit License**
  (<https://developer.android.com/studio/terms.html>), Google's terms for using them in Android apps.

To refresh this section after adding or updating a library:
`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`, then read the license of each new
library from its POM file.

## 3. Pictures that come with the lessons

The 30 pictures of the built-in lesson “La maison et la vie quotidienne”
(`app/src/main/assets/lessons/fr-v01/*.png`) are from **Fluent UI Emoji** by Microsoft
(<https://github.com/microsoft/fluentui-emoji>, the “3D” PNG files, 256 × 256 pixels), used unchanged
apart from their file names. They are published under the **MIT License**; the license was read from the
repository's `LICENSE` file on 2026-12-01.

| File | Emoji | File | Emoji | File | Emoji |
|---|---|---|---|---|---|
| `maison` | House | `eau` | Droplet | `femme` | Woman |
| `porte` | Door | `lait` | Glass of milk | `fille` | Girl |
| `fenetre` | Window | `cafe` | Hot beverage | `livre` | Closed book |
| `lit` | Bed | `oeuf` | Egg | `telephone` | Mobile phone |
| `chaise` | Chair | `poisson` | Fish | `ordinateur` | Laptop |
| `cle` | Key | `gateau` | Shortcake | `voiture` | Automobile |
| `douche` | Shower | `grandmere` | Old woman | `sac` | Handbag |
| `pain` | Bread | `grandpere` | Old man | `montre` | Watch |
| `fromage` | Cheese wedge | `bebe` | Baby | `stylo` | Pen |
| `pomme` | Red apple | `homme` | Man | `argent` | Money bag |

```
MIT License

Copyright (c) Microsoft Corporation.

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
SOFTWARE
```

A picture from another source needs its own entry here before it is added to a lesson.

## 4. Tools used only to build and test

These are not part of the installed app.

| Tool | License |
|---|---|
| Gradle, Android Gradle Plugin, Kotlin Gradle plugin, KSP, the Hilt compiler | Apache License 2.0 |
| Roborazzi, AndroidX Test, Espresso | Apache License 2.0 |
| Robolectric | MIT License |
| JUnit 4 | Eclipse Public License 1.0 |
| JUnit 6 (Jupiter, Platform) | Eclipse Public License 2.0 |

## If the app is ever shared with someone else

Today the app is only installed on my own phone. Before giving the app or its code to anyone:

- add the full Apache-2.0 license text to the project, and show it, the py-fsrs license, the
  Protocol Buffers license, the commonmark-java license and the Fluent UI Emoji license above on an
  "Open-source licenses" screen inside the app, with a link to Google's terms for Play services;
- check this file against the dependency list again.
