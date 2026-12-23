# 📍 GeoPoints-Kln

**Your survey points, on a map, in your pocket.**

You measured it on site. Now see it: drop a point file on your phone and GeoPoints draws it over streets, satellite or terrain, lines it up with your DXF drawing and tells you how far you are from any point.

## Features

- Open TXT, CSV, KML and GPX files, with a review step for column order (P E N Z D / P N E Z D) and a text editor.
- WGS84, UTM, Egypt 1907 belts, or any EPSG / PROJ string.
- Streets (OpenStreetMap), satellite, topographic and offline plan views.
- DXF underlay with layers, colors, arcs and text.
- Tap a point for distance, bearing, coordinates and height.
- Add points from averaged GPS, typed coordinates, a long press or by recording while you walk.
- Export CSV, KML, GPX and DXF.
- Material 3 Expressive look, color themes and light or dark mode.
- Battery and privacy friendly: GPS runs only when a task needs it.

## A note on accuracy

Phone GPS is usually good to a few metres. Use it to find and sketch points, and a survey-grade (RTK) receiver for setting out and measured work.

## Build

Push to GitHub and run Actions > **Android APK**, or run `gradle :app:assembleRelease` (JDK 17). Requires Android 10 or newer.

Developed by **Eng. Ahmed Wael**.
