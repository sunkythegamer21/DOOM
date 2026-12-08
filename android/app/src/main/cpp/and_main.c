// Engine thread, system calls and single player "network".
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "doomdef.h"
#include "doomstat.h"
#include "d_main.h"
#include "d_net.h"
#include "g_game.h"
#include "i_net.h"
#include "i_sound.h"
#include "i_system.h"
#include "i_video.h"
#include "m_argv.h"
#include "m_misc.h"
#include "port.h"

//
// system
//
static int	mb_used = 48;
static ticcmd_t	emptycmd;
static char	errorfile[1024];

void I_Tactile(int on, int off, int total) { (void)on; (void)off; (void)total; }
ticcmd_t *I_BaseTiccmd(void) { return &emptycmd; }

byte *I_ZoneBase(int *size)
{
    *size = mb_used * 1024 * 1024;
    return malloc(*size);
}

static int64_t now_ms(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

// 35 Hz game clock; stands still while the app is in the background
int I_GetTime(void)
{
    static int64_t base;
    if (!base)
	base = now_ms();
    return (int)((now_ms() - base - port_paused_ms()) * TICRATE / 1000);
}

void I_Init(void) { I_InitSound(); }
void I_WaitVBL(int count) { usleep(count * (1000000 / 70)); }
void I_BeginRead(void) {}
void I_EndRead(void) {}

byte *I_AllocLow(int length)
{
    return calloc(1, length);
}

// Java closes the activity and then kills the game process, so the engine
// thread only has to stop here.
void I_Quit(void)
{
    M_SaveDefaults();
    fflush(NULL);
    port_halt();
}

void I_Error(char *error, ...)
{
    va_list	ap;
    char	msg[512];
    FILE	*f;

    va_start(ap, error);
    vsnprintf(msg, sizeof(msg), error, ap);
    va_end(ap);

    fprintf(stderr, "Error: %s\n", msg);
    if ((f = fopen(errorfile, "w")))	// the launcher shows this
    {
	fputs(msg, f);
	fclose(f);
    }
    fflush(NULL);
    port_halt();
}

//
// network: one local player
//
static doomcom_t localcom;

void I_InitNetwork(void)
{
    doomcom = &localcom;
    doomcom->id = DOOMCOM_ID;
    doomcom->ticdup = 1;
    doomcom->numnodes = 1;
    doomcom->numplayers = 1;
    doomcom->consoleplayer = 0;
    netgame = false;
    deathmatch = false;
}

void I_NetCmd(void) {}

//
// engine thread
//
static void *engine(void *arg)
{
    static char *argv[] = { "doom", NULL };
    (void)arg;
    myargc = 1;
    myargv = argv;
    D_DoomMain();
    return NULL;
}

void port_start(const char *waddir, const char *homedir)
{
    static int		started;
    pthread_t		thread;
    pthread_attr_t	attr;
    char		logfile[1024];

    if (started)
	return;
    started = 1;

    setenv("DOOMWADDIR", waddir, 1);
    setenv("HOME", homedir, 1);
    if (chdir(homedir))		// savegames are written to the cwd
	perror("chdir");
    snprintf(errorfile, sizeof(errorfile), "%s/doom_error.txt", homedir);
    unlink(errorfile);
    snprintf(logfile, sizeof(logfile), "%s/doom.log", homedir);
    if (!freopen(logfile, "w", stdout))
	perror("log");

    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 8 * 1024 * 1024);	// uses alloca
    pthread_create(&thread, &attr, engine, NULL);
    pthread_attr_destroy(&attr);
}
