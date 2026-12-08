// Framebuffer, input queue and pause.
#include <pthread.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "doomdef.h"
#include "doomstat.h"
#include "d_main.h"
#include "i_system.h"
#include "i_video.h"
#include "m_misc.h"
#include "v_video.h"
#include "port.h"

extern boolean	messageToPrint;
extern boolean	messageNeedsInput;
extern int	saveStringEnter;

static pthread_mutex_t	lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t	resumed = PTHREAD_COND_INITIALIZER;

static uint32_t	palette[256];
static uint32_t	frame[PORT_W * PORT_H];
static int	framenum;

#define QUEUE 256
static struct { int down, key; } queue[QUEUE];
static int	qhead, qtail;
static int	turn;
static int	weaponrequest;
static int	paused_flag;
static int	paused_total;
static int	state;

volatile float	port_forward, port_side;

void port_key(int down, int doomkey)
{
    pthread_mutex_lock(&lock);
    if ((qhead + 1) % QUEUE != qtail)
    {
	queue[qhead].down = down;
	queue[qhead].key = doomkey;
	qhead = (qhead + 1) % QUEUE;
    }
    pthread_mutex_unlock(&lock);
}

void port_turn(int dx)
{
    pthread_mutex_lock(&lock);
    turn += dx;
    pthread_mutex_unlock(&lock);
}

void port_move(float forward, float side)
{
    port_forward = forward;
    port_side = side;
}

void port_weapon(int direction)
{
    pthread_mutex_lock(&lock);
    weaponrequest = direction;
    pthread_mutex_unlock(&lock);
}

void port_pause(int paused)
{
    pthread_mutex_lock(&lock);
    paused_flag = paused;
    if (!paused)
	pthread_cond_signal(&resumed);
    pthread_mutex_unlock(&lock);
}

void port_halt(void)
{
    __atomic_store_n(&state, STATE_QUIT, __ATOMIC_RELAXED);
    for (;;)
	pause();
}

int port_state(void) { return __atomic_load_n(&state, __ATOMIC_RELAXED); }
int port_paused_ms(void) { return __atomic_load_n(&paused_total, __ATOMIC_RELAXED); }

int port_frame(uint32_t *argb, int lastframe)
{
    int n;
    pthread_mutex_lock(&lock);
    n = framenum;
    if (n != lastframe)
	memcpy(argb, frame, sizeof(frame));
    pthread_mutex_unlock(&lock);
    return n;
}

// Number keys select weapon slots; step to the next slot the player owns.
static int weaponslot_key(int direction)
{
    player_t	*p = &players[consoleplayer];
    int		slot, i;

    slot = p->pendingweapon != wp_nochange ? p->pendingweapon : p->readyweapon;
    if (slot == wp_chainsaw)
	slot = wp_fist;
    else if (slot == wp_supershotgun)
	slot = wp_shotgun;

    for (i = 0; i < 7; i++)
    {
	slot = (slot + direction + 7) % 7;
	if (p->weaponowned[slot]
	    || (slot == wp_shotgun && p->weaponowned[wp_supershotgun]))
	    return '1' + slot;
    }
    return 0;
}

static void post(evtype_t type, int d1, int d2, int d3)
{
    event_t ev;
    ev.type = type;
    ev.data1 = d1;
    ev.data2 = d2;
    ev.data3 = d3;
    D_PostEvent(&ev);
}

void I_StartTic(void)
{
    static int	weaponkey, weapontics;
    char	seen[256] = {0};
    int		dx, request;

    if (weaponkey && --weapontics <= 0)
    {
	post(ev_keyup, weaponkey, 0, 0);
	weaponkey = 0;
    }

    pthread_mutex_lock(&lock);
    while (qtail != qhead)
    {
	int key = queue[qtail].key & 255;
	// A tap can press and release between two tics. Hold the release
	// back one tic so the game gets to see the key.
	if (queue[qtail].down)
	    seen[key] = 1;
	else if (seen[key])
	    break;
	post(queue[qtail].down ? ev_keydown : ev_keyup, key, 0, 0);
	qtail = (qtail + 1) % QUEUE;
    }
    dx = turn;
    turn = 0;
    request = weaponrequest;
    weaponrequest = 0;
    pthread_mutex_unlock(&lock);

    if (dx && !menuactive)
	post(ev_mouse, 0, dx, 0);

    if (request && !weaponkey && gamestate == GS_LEVEL && !menuactive
	&& (weaponkey = weaponslot_key(request)))
    {
	post(ev_keydown, weaponkey, 0, 0);
	weapontics = 3;
    }
}

static void wait_while_paused(void)
{
    struct timespec a, b;

    pthread_mutex_lock(&lock);
    if (paused_flag)
    {
	pthread_mutex_unlock(&lock);
	M_SaveDefaults();	// Android may kill us from here on
	clock_gettime(CLOCK_MONOTONIC, &a);
	pthread_mutex_lock(&lock);
	while (paused_flag)
	    pthread_cond_wait(&resumed, &lock);
	clock_gettime(CLOCK_MONOTONIC, &b);
	__atomic_add_fetch(&paused_total,
	    (int)((b.tv_sec - a.tv_sec) * 1000 + (b.tv_nsec - a.tv_nsec) / 1000000),
	    __ATOMIC_RELAXED);
    }
    pthread_mutex_unlock(&lock);
}

void I_FinishUpdate(void)
{
    int i, s = 0;

    if (menuactive)
	s |= STATE_MENU;
    if (messageToPrint && messageNeedsInput)
	s |= STATE_PROMPT;
    if (gamestate == GS_LEVEL && usergame && !demoplayback)
	s |= STATE_LEVEL;
    if (automapactive)
	s |= STATE_MAP;
    if (saveStringEnter)
	s |= STATE_TYPING;
    if (usergame && (gamestate == GS_INTERMISSION || gamestate == GS_FINALE))
	s |= STATE_BETWEEN;
    __atomic_store_n(&state, s, __ATOMIC_RELAXED);

    pthread_mutex_lock(&lock);
    for (i = 0; i < PORT_W * PORT_H; i++)
	frame[i] = palette[screens[0][i]];
    framenum++;
    pthread_mutex_unlock(&lock);

    wait_while_paused();
}

void I_SetPalette(byte *pal)
{
    int i;
    for (i = 0; i < 256; i++, pal += 3)
	palette[i] = 0xff000000u
	    | (uint32_t)gammatable[usegamma][pal[0]] << 16
	    | (uint32_t)gammatable[usegamma][pal[1]] << 8
	    | (uint32_t)gammatable[usegamma][pal[2]];
}

void I_ReadScreen(byte *scr) { memcpy(scr, screens[0], PORT_W * PORT_H); }
void I_InitGraphics(void) {}
void I_ShutdownGraphics(void) {}
void I_UpdateNoBlit(void) {}
void I_StartFrame(void) {}
