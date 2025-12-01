# Emotion Recognition App

Ez a projekt egy Android alkalmazásból és egy Python backendből áll, amely képes a beszéd érzelmi töltetének elemzésére.

## Funkciók

- **Hangrögzítés:** Az Android alkalmazás rögzíti a felhasználó beszédét.
- **Audio Visualizer:** Valós idejű, tükrözött spektrumú vizualizáció a rögzítés közben.
- **Érzelemfelismerés:** A rögzített hangot a backend elemzi egy előtanított mesterséges intelligencia modell segítségével.
- **Eredmény megjelenítése:** Az alkalmazás kiírja a felismert érzelmet és a megbízhatósági szintet.

## Projekt Struktúra

- **`android_app/`**: A kliens oldali Android alkalmazás forráskódja (Kotlin, Jetpack Compose).
- **`backend/`**: A szerver oldali kód (Python, FastAPI, Transformers).

## Telepítés és Futtatás

### 1. Backend (Szerver)

A backend futtatásához Python telepítése szükséges.

1.  Nyiss egy terminált a projekt gyökérkönyvtárában.
2.  Telepítsd a függőségeket:
    ```bash
    pip install -r backend/requirements.txt
    ```
3.  Indítsd el a szervert:
    ```bash
    python backend/main.py
    ```
    A szerver a `http://0.0.0.0:8000` címen fog futni.

### 2. Android Alkalmazás

1.  Nyisd meg az `android_app` mappát Android Studio-ban.
2.  Szinkronizáld a Gradle projektet.
3.  Futtasd az alkalmazást egy emulátoron vagy fizikai eszközön.

**Fontos:**
- Ha emulátort használsz, a `http://10.0.0.2:8000` cím eléri a host gép localhost-ját (ez az alapértelmezett beállítás a kódban).
- Ha fizikai eszközt használsz, módosítanod kell a `BASE_URL`-t a `MainActivity.kt` fájlban a számítógéped helyi IP címére (pl. `http://192.168.x.x:8000/`).

## Technológiák

- **Android:** Kotlin, Jetpack Compose, Retrofit (hálózati kommunikáció).
- **Backend:** Python, FastAPI, Hugging Face Transformers (`superb/wav2vec2-base-superb-er` modell), Librosa, PyTorch.
