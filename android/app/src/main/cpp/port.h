// Platform layer of the Android port: what the Java side can call.
#ifndef DOOM_PORT_H
#define DOOM_PORT_H
#include <stdint.h>

#define PORT_RATE	44100
#define PORT_W		320
#define PORT_H		200

#define STATE_MENU	1	// menu open
#define STATE_PROMPT	2	// yes/no question on screen
#define STATE_LEVEL	4	// playing a level (not a demo)
#define STATE_MAP	8	// automap open
#define STATE_TYPING	16	// naming a savegame
#define STATE_BETWEEN	32	// intermission or story text of a real game
#define STATE_QUIT	64	// the engine stopped: close the activity

// all of these are safe to call from any thread
void port_start(const char *waddir, const char *homedir);
void port_key(int down, int doomkey);
void port_turn(int dx);
void port_move(float forward, float side);	// -1 .. 1
void port_weapon(int direction);		// -1 previous, +1 next
void port_pause(int paused);
int  port_state(void);
int  port_frame(uint32_t *argb, int lastframe);	// returns frame number
void port_audio(int16_t *stereo, int frames);

// used between the platform files
int  port_paused_ms(void);
void port_halt(void);	// never returns
#endif
