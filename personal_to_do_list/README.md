# BlossomHeart — Personal To-Do List (Java JDBC + MySQL)

A pleasant pink, heart-themed Personal To-Do List & Creative Studio web application built with **Java 21 (`HttpServer` + JDBC)** and **MySQL**, featuring user accounts, priority management, real MySQL-backed Undo History, small identification images for all dashboard options, and a Creative Vault for saving **texts, images, and drawings**.

## Quick Start
1. Ensure MySQL (`MySQL2610` on `localhost:3306`) is running. Credentials can be adjusted in `db.properties`.
2. Double-click `start_server.bat` (or run `MainServer`).
3. Open **http://localhost:8080** in your browser.
4. Click **Try Demo Account** (`blossom` / `sweet123`) or create your own account!

## Features
- **Users & Profiles**: Salted SHA-256 authentication, custom identification avatars, daily heart goal, custom affirmation, and 3 pink palette themes (`Rose Blush`, `Strawberry Milk`, `Lavender Berry`).
- **Tasks & Priorities**: Create, edit, pin, filter, search, complete with celebratory heart bursts, and organize on the Priority Heart Board (`HIGH`, `MEDIUM`, `LOW`).
- **Real MySQL Undo History**: Every create, update, toggle, and delete writes a JSON snapshot to `undo_history` in MySQL so you can undo/restore any action with one click or `Ctrl+Z`.
- **Creative Vault (Texts, Images & Drawings)**:
  - Save styled sticky text notes.
  - Upload images via drag-and-drop or file picker.
  - Paint directly on the built-in HTML5 Drawing Studio (Pen, Heart Stamp, Eraser, Color Swatches, Stroke Undo) and save to MySQL.
  - Link any note, image, or drawing directly to a task.
- **Heart Focus Timer**: Pomodoro timer (`25m`, `15m`, `5m`) that logs completed focus sessions into MySQL.
