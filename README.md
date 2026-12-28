# Safe Car Assistant

[![Tests](https://github.com/Spoortik-26394/safe-car-assistant/actions/workflows/tests.yml/badge.svg)](https://github.com/Spoortik-26394/safe-car-assistant/actions/workflows/tests.yml)

An Android car voice-assistant prototype where **language understanding can suggest an action, but only fixed safety rules can approve it**.

> **Prototype only. Not for use in a real vehicle.** The car, places and phone calls are all simulated. It cannot contact emergency services. In a real US emergency, call 911 yourself.

![The door request is blocked at 5 km/h because the car is moving](docs/blocked-door.png)

## What it does

| Driver says | What happens |
|---|---|
| "I am cold" | Raises the temperature by 2 C, within 16-28 C |
| "Turn on the wiper" | Turns the wipers on. Asks before turning them off in rain while moving |
| "Open the door" (stopped) | Opens only if the car is in Park and the area by the door is clear. Asks first in a traffic lane or if a rear child lock is on |
| "Open the door" (moving, any speed) | Refuses and shows why, then asks: a break, another place, or an emergency? |
| "I need a break" | Suggests up to three stops, smallest detour first, and adds the chosen one to the route |
| "I feel dizzy" | Suggests the closest stops, ignoring the detour |
| "It's an emergency" | 10-second countdown with cancel, then a **simulated** call |

The assistant updates the route. The driver still drives the car.

![The car is parked, but the door waits because a cyclist is approaching](docs/waiting-cyclist.png)

## Run the app

1. Open this folder in Android Studio, not the `app` folder inside it.
2. If Android Studio says the Gradle JVM is incompatible, choose **Use JVM 21**. The project uses Gradle 8.10.2, which doesn't run on Java 25.
3. Let Gradle sync, then choose an emulator on API 26 or newer.
4. Choose the `app` configuration, press Run and rotate the emulator to landscape.

Checked on Windows 11 with the Medium Phone emulator (API 37). If the emulator closes because of a graphics driver crash, set its graphics acceleration to **Software** and cold boot it.

Use the left side to change the simulated car: speed, gear, a passing cyclist, rain and so on. On the right, tap a suggested phrase, type one or press Talk. Talk needs a speech service, which some emulators don't have.

If you stay silent after asking to open the door while moving, the assistant asks if you're okay and then starts the simulated emergency countdown.

## Run without Android

```
./gradlew :core:test
./gradlew :core:run -q --console=plain
./gradlew :core:run -q --console=plain --args="chat"
```

Needs JDK 17 or 21.

On Windows, use `gradlew.bat`. In the terminal version only, you can add a test contact by putting `emergency.contact=` and your number in `local.properties`, which Git ignores. Calls are still simulated.

## Structure

| Module | Contents |
|---|---|
| `core` | Safety rules, conversation, stop planning, simulated car and tests. No Android code |
| `app` | The Android screen. It has no safety rules of its own |

```
words -> IntentParser -> Assistant -> SafetyEngine -> Vehicle -> read back
         (untrusted)                  (fixed rules)
```

- **Any movement blocks the door**, forwards or backwards.
- **Unknown is not safe.** A failed speed sensor blocks the door.
- **Rules are checked again** after the driver says "yes" and while waiting for a cyclist to pass.
- **911 is refused in code**, and tests check this.

## Limitations

- Understanding is keyword-based. No AI model is connected yet.
- Places, travel times and sensor values are invented.
- It does not control a real or emulated vehicle's climate, doors or wipers.
- One speed value is trusted without checking its age or a second source.
- Inspired by ISO 26262, not compliant with it.
