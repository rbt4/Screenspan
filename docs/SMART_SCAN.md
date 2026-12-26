# How Smart Scan works

One APK runs on both devices. The TV projects a test pattern and plays the video; the phone takes the photo and does the maths.

The pattern has four strongly coloured markers near the corners of the beam. From one photo, OpenCV:

1. finds the four markers;
2. works out how the camera's view maps to the projector's (a homography);
3. looks for the edges of the real screen;
4. ranks the candidates by shape, border, size and position;
5. converts the chosen corners into projector coordinates;
6. shows one red outline to confirm.

If it cannot find the screen, the beam is still solved and you tap the four screen corners yourself.
