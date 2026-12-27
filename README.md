# CronoPlan — Planeador Híbrido (Web PWA + Android) con Cuenta Regresiva y Google Calendar

**CronoPlan** es una solución **híbrida** compuesta por:
1. **Aplicación Web + PWA (`web/`)**: lista para usar **hoy mismo** en tu PC (con **Gadget Flotante siempre encima** vía *Document Picture-in-Picture*) y en tu celular (instalable como PWA + **Modo Pantalla de Enfoque** con *Screen Wake Lock*).
2. **Aplicación Nativa Android (`app/`)**: proyecto en Kotlin + Jetpack Compose + Room + **Widget Nativo de Pantalla de Inicio** con `<Chronometer android:countDown="true" />`.

Ambas versiones comparten la misma lógica de **semáforo psicológico de urgencia (Verde → Amarillo → Rojo)** y **sincronización bidireccional con Google Calendar**.

---

## Opción 1: Usar la Web + PWA ahora mismo (PC y Celular)

```bash
node web/server.js
```

Luego abre **http://localhost:5173** en Chrome o Edge:
- Pulsa **⏱ Gadget Flotante** para abrir la mini-ventana de cuenta regresiva **siempre encima** de tus demás programas.
- Pulsa **📱 Pantalla Enfoque** para el modo a pantalla completa (ideal para dejar el celular sobre tu escritorio).
- Pulsa **⬇ Instalar App** (o el ícono de instalar en la barra de Chrome/Edge) para usarla como aplicación PWA independiente.
- Para conectar **Google Calendar** en la PWA: crea un **ID de cliente OAuth de tipo "Aplicación web"** en Google Cloud Console agregando `http://localhost:5173` en *Orígenes autorizados de JavaScript*, y pégalo en la pestaña **☁ Google y Gadget**.

---

## Opción 2: Aplicación Nativa Android (Widget en Pantalla de Inicio)

---

## Características principales

1. **Widget en la Pantalla de Inicio con Tiempo Regresivo en Vivo**
   - Usa `<Chronometer android:countDown="true" />` de Android para mostrar los segundos corriendo **en tiempo real** directamente en tu pantalla de inicio sin drenar batería.
   - **Cambio de color automático por urgencia**:
     - **Verde (`EN TIEMPO`)**: > 50% del tiempo disponible y más de 2 horas restantes.
     - **Amarillo (`ATENCIÓN`)**: entre 20% y 50% restante, o menos de 2 horas.
     - **Rojo (`¡URGENTE!`)**: < 20% restante o menos de 30 minutos (o vencida).
   - Barra de progreso horizontal que se va vaciando conforme se acerca la fecha límite.
   - Botones rápidos en el widget: marcar como completada (`✓`) y actualizar (`↻`).
   - Vista de la siguiente actividad en cola.

2. **Modo Local Inmediato + Datos de Prueba**
   - Al abrir la app por primera vez, se precargan 4 actividades de ejemplo en zona **Roja**, **Amarilla** y **Verde** para que pruebes tanto la app como el widget de inmediato.
   - Base de datos local **Room** (`cronoplan.db`) para funcionar incluso sin conexión.

3. **Sincronización Bidireccional con Google Calendar**
   - Lee eventos próximos de tu calendario principal (`primary`) y sube/actualiza/elimina las actividades que crees o edites en CronoPlan.
   - Sincronización manual desde la pestaña **Google y Widget** y sincronización automática en segundo plano cada 15 minutos con **WorkManager**.

---

## Cómo compilar y probar la aplicación

> **Requisitos en tu PC**: [Android Studio](https://developer.android.com/studio) (incluye JDK 17+ y Android SDK 35 automáticamente).

1. Abre **Android Studio** y selecciona **Open** → elige esta carpeta (`e:\Proyectos\Planeador de actividades`).
2. Espera a que Gradle sincronice las dependencias automáticamente.
3. Conecta tu teléfono Android (con depuración USB activada) o inicia un emulador Android (API 26+).
4. Pulsa **Run ▶** (`app`).
5. Para colocar el gadget en tu pantalla de inicio:
   - Ve a la pestaña **Google y Widget** dentro de la app y pulsa **"Añadir Widget a la Pantalla de Inicio"**, o
   - Mantén presionado un espacio vacío en tu pantalla de inicio → **Widgets** → **CronoPlan · Cuenta Regresiva**.

---

## Cómo habilitar la sincronización con tu cuenta de Google Calendar

Para que Google te permita iniciar sesión con OAuth en tu compilación local:

1. Entra a [Google Cloud Console](https://console.cloud.google.com/) y crea (o selecciona) un proyecto.
2. Ve a **APIs y servicios → Biblioteca** y habilita **Google Calendar API**.
3. Ve a **APIs y servicios → Pantalla de consentimiento de OAuth**:
   - Tipo: **Externo** (en modo *Testing*, añade tu correo de Gmail como usuario de prueba).
   - Agrega el alcance (scope): `https://www.googleapis.com/auth/calendar`.
4. Ve a **APIs y servicios → Credenciales → Crear credenciales → ID de cliente de OAuth**:
   - Tipo de aplicación: **Android**.
   - Nombre del paquete: `com.cronoplan.app`
   - Huella digital del certificado **SHA-1**: obtenla ejecutando en Android Studio el task de Gradle `signingReport` (o `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`).
5. Guarda las credenciales, abre **CronoPlan** en tu teléfono, ve a **Google y Widget** y pulsa **"Conectar con Google Calendar"**.
