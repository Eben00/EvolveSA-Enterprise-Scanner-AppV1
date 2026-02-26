# EvolveSA Enterprise Scanner

A production-grade Android application for scanning South African Driver's Licenses and Vehicle License Disks. Built with modern Android architecture and enterprise features.

## Features

### ✅ Full CameraX Live Analyzer
- Real-time barcode detection using CameraX
- ML Kit integration for PDF417 and OCR
- Optimized frame processing with throttling
- Lifecycle-aware camera management

### ✅ Proper South African Driver's License PDF417 Decoding
- Full SA Driver's License PDF417 decoder
- Supports version 01 encoding standard
- Extracts all fields: ID number, surname, initials, license number, dates, vehicle codes
- Handles Professional Driving Permit (PrDP) data
- Validates SA ID numbers using Luhn algorithm

### ✅ Structured Field Extraction
- ID Number with validation
- Surname and Initials
- License Number
- Valid From/To dates
- Vehicle Categories with descriptions
- Driver Restrictions
- Country of Issue

### ✅ Intelligent Photo Region Detection
- Real-time card alignment detection
- Corner markers and guidance overlay
- Color-coded feedback (red/yellow/green)
- Aspect ratio matching for ID-1 cards
- Wrong card type detection

### ✅ Vehicle Disk OCR with VIN Cleanup + Expiry Validation
- ML Kit Text Recognition for vehicle disks
- VIN extraction with 17-character validation
- VIN check digit verification
- Registration number recognition (all SA provinces)
- Expiry date extraction and validation
- Vehicle make/model detection
- Tare weight, GVM, seating capacity extraction

### ✅ Repository + Offline Sync
- Room database for local persistence
- Repository pattern with offline-first architecture
- Background sync using WorkManager
- Batch upload support
- Retry logic with exponential backoff
- Automatic cleanup of old synced data

### ✅ JWT Auth + Token Refresh
- JWT token management with DataStore
- Automatic token refresh before expiry
- Secure token storage
- OkHttp interceptor for automatic authentication
- 401 handling with retry

### ✅ Production-Grade Error Handling
- Comprehensive exception hierarchy
- Network error handling with user-friendly messages
- Camera error recovery
- OCR error fallback strategies
- Timber logging with debug/release trees

## Architecture

```
app/
├── src/main/java/com/evolvesa/scanner/
│   ├── auth/           # JWT authentication
│   ├── camera/         # CameraX analyzers
│   ├── data/           # Repository, local, remote, sync
│   ├── di/             # Hilt dependency injection
│   ├── model/          # Data models
│   ├── ocr/            # OCR processing
│   ├── pdf417/         # PDF417 decoder
│   ├── ui/             # Activities and ViewModels
│   └── util/           # Utilities
```

## Tech Stack

- **Language**: Kotlin
- **Architecture**: MVVM with Repository pattern
- **Dependency Injection**: Hilt
- **Camera**: CameraX
- **ML/AI**: ML Kit (Barcode Scanning, Text Recognition)
- **Database**: Room
- **Networking**: Retrofit + OkHttp
- **Background Work**: WorkManager
- **Storage**: DataStore

## Setup

1. Clone the repository
2. Open in Android Studio
3. Update `BASE_URL` in `AppModule.kt` with your API endpoint
4. Build and run

## Configuration

### API Endpoint
Update the base URL in `di/AppModule.kt`:
```kotlin
val baseUrl = "https://your-api-endpoint.com/"
```

### Authentication
Implement your login endpoint in `ui/auth/AuthViewModel.kt`.

## License

Copyright © 2024 EvolveSA. All rights reserved.
