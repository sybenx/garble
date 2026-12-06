# Truck checklist (2025 Maverick, plain Bluetooth)

Before you start: Garble is the digital assistant (Settings > Apps > Default apps). In Garble,
Settings > Assistant and voice > In the car: pick the truck under "Your car". Leave "Messages in
the car without unlocking" off for the first run. The phone is paired and connected to the
truck. SYNC may give the phone's assistant only on a long press of the voice button; try both.

"Works" means: one short beep from the truck speakers, you speak into the truck's mic, the
answer comes out of the truck speakers, and the radio or music comes back about 1.5 s after
the last word.

1. **Unlocked, screen on, nothing playing.** Press the button, say "what time is it". Works,
   and the Garble sheet shows over whatever app was open.
2. **Locked, screen off, phone in a pocket.** Press, say "what time is it". Works, and the screen
   stays off.
3. **Radio playing.** Press, ask the weather or the time. The radio cuts out for the beep and the
   answer, then comes back.
4. **Music from the phone.** Same. The music app pauses, then resumes by itself.
5. **A question.** Locked: "call" plus a name that matches two contacts. Garble says "Which one?"
   with the names, listens again without a press, and calls the one you name.
6. **Call on a locked phone.** "Call <someone>". It asks "Should I call ...?" (or asks which
   one), you say yes, and the call goes through the truck.
7. **Directions on a locked phone.** "Take me to <a contact's name>" and "navigate to <a
   place>". The maps app starts the route. Unlock afterwards to see if it opened behind the
   lock screen or over it.
8. **Still locked behind unlock.** Locked: "open the camera" and "read my messages". Both say
   "Unlock your phone first." Then turn on "Messages in the car without unlocking" and ask
   again: messages are read out and "reply ..." sends after your yes.
9. **During a phone call.** While on a call, press the button. Garble must not take the audio
   and the call goes on undisturbed. Then have someone call you while Garble is answering: the
   answer stops and the call rings through normally.
10. **Bluetooth drops mid-session.** Press, start a long question, then turn Bluetooth off on the
    phone (or turn the truck off). Garble stops; nothing keeps talking from the phone speaker.
11. **No car.** Away from the truck, with no Bluetooth, use Garble as usual: nothing should be
    different from before.

If something fails, open Garble > Settings > Assistant and voice > voice log and share it; the
button turns show as `car_button`. `adb logcat -s GarHandsFree GarVoiceCommand` shows the link
opening, coming up and closing.
