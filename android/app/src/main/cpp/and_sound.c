// Software mixer for the sound effects plus a small synth for the MUS music.
// The Android audio thread pulls samples through port_audio().
#include <math.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "doomdef.h"
#include "i_sound.h"
#include "sounds.h"
#include "w_wad.h"
#include "z_zone.h"
#include "port.h"

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

//
// sound effects
//
#define CHANNELS 16

typedef struct { unsigned char *data; int len, rate; } sample_t;

typedef struct
{
    const sample_t	*s;
    double		pos, step;
    int			left, right;	// 0..255
    int			handle;
} channel_t;

static sample_t		samples[NUMSFX];
static channel_t	channels[CHANNELS];
static int		nexthandle = 1;

static const sample_t *load_sample(int id)
{
    sfxinfo_t		*sfx = &S_sfx[id];
    sample_t		*s = &samples[id];
    char		name[16];
    unsigned char	*raw;
    int			lump, size, len;

    if (s->data)
	return s;

    snprintf(name, sizeof(name), "ds%s", sfx->link ? sfx->link->name : sfx->name);
    lump = W_CheckNumForName(name);
    if (lump < 0)			// not in this IWAD
	lump = W_CheckNumForName("dspistol");
    if (lump < 0)
	return NULL;

    size = W_LumpLength(lump);
    if (size <= 8)
	return NULL;
    raw = W_CacheLumpNum(lump, PU_STATIC);
    len = raw[4] | raw[5] << 8 | raw[6] << 16 | (unsigned)raw[7] << 24;
    if (len <= 0 || len > size - 8)
	len = size - 8;
    s->rate = raw[2] | raw[3] << 8;
    s->len = len;
    s->data = malloc(len);
    memcpy(s->data, raw + 8, len);
    Z_ChangeTag(raw, PU_CACHE);
    return s;
}

static void set_params(channel_t *c, int vol, int sep, int pitch)
{
    if (vol < 0) vol = 0;
    if (vol > 15) vol = 15;
    c->left = vol * 17 * (sep > 128 ? 255 - sep : 127) / 127;
    c->right = vol * 17 * (sep < 128 ? sep : 127) / 127;
    c->step = (double)c->s->rate / PORT_RATE * pow(2.0, (pitch - 128) / 64.0);
}

int I_GetSfxLumpNum(sfxinfo_t *sfx)
{
    char name[16];
    int lump;
    snprintf(name, sizeof(name), "ds%s", sfx->name);
    lump = W_CheckNumForName(name);
    return lump < 0 ? W_GetNumForName("dspistol") : lump;
}

int I_StartSound(int id, int vol, int sep, int pitch, int priority)
{
    const sample_t	*s;
    channel_t		*c = &channels[0];
    int			i, handle;

    (void)priority;		// s_sound.c already did the priority work
    if (id < 1 || id >= NUMSFX || !(s = load_sample(id)))
	return -1;

    pthread_mutex_lock(&lock);
    for (i = 0; i < CHANNELS; i++)
    {
	if (!channels[i].s) { c = &channels[i]; break; }
	if (channels[i].handle < c->handle) c = &channels[i];	// oldest
    }
    handle = nexthandle++;
    c->s = s;
    c->pos = 0;
    c->handle = handle;
    set_params(c, vol, sep, pitch);
    pthread_mutex_unlock(&lock);
    return handle;
}

static channel_t *find(int handle)
{
    int i;
    for (i = 0; i < CHANNELS; i++)
	if (channels[i].s && channels[i].handle == handle)
	    return &channels[i];
    return NULL;
}

void I_StopSound(int handle)
{
    channel_t *c;
    pthread_mutex_lock(&lock);
    if ((c = find(handle)))
	c->s = NULL;
    pthread_mutex_unlock(&lock);
}

int I_SoundIsPlaying(int handle)
{
    int playing;
    pthread_mutex_lock(&lock);
    playing = find(handle) != NULL;
    pthread_mutex_unlock(&lock);
    return playing;
}

void I_UpdateSoundParams(int handle, int vol, int sep, int pitch)
{
    channel_t *c;
    pthread_mutex_lock(&lock);
    if ((c = find(handle)))
	set_params(c, vol, sep, pitch);
    pthread_mutex_unlock(&lock);
}

//
// music: MUS sequencer (140 ticks per second) driving simple waveforms
//
#define VOICES 32
#define PERCUSSION 15

typedef enum { W_SQUARE, W_TRIANGLE, W_SAW, W_PULSE, W_NOISE, W_KICK } wave_t;

typedef struct
{
    int		on, channel, note, released;
    wave_t	wave;
    double	phase, freq;
    float	env, attack, decay, release, gain;
} voice_t;

static struct { int program, volume, pan, lastvol; double bend; } mus[16];
static voice_t		voices[VOICES];
static unsigned char	*song;
static int		songlen, scorestart, songpos;
static int		playing, looping, songpaused;
static int		delay;		// MUS ticks until the next event group
static double		ticksamples;	// samples left in the current MUS tick
static int		musicvolume = 8;
static unsigned		noise = 1;

static void all_notes_off(void)
{
    memset(voices, 0, sizeof(voices));
}

static void rewind_song(void)
{
    int i;
    for (i = 0; i < 16; i++)
    {
	mus[i].program = 0;
	mus[i].volume = 100;
	mus[i].pan = 64;
	mus[i].lastvol = 100;
	mus[i].bend = 1.0;
    }
    songpos = scorestart;
    delay = 0;
    ticksamples = 0;
}

static void note_on(int channel, int note, int volume)
{
    voice_t	*v = &voices[0];
    int		i, program = mus[channel].program;
    float	secs = 1.0f / PORT_RATE;

    for (i = 0; i < VOICES; i++)
    {
	if (!voices[i].on) { v = &voices[i]; break; }
	if (voices[i].env < v->env) v = &voices[i];	// quietest
    }
    memset(v, 0, sizeof(*v));
    v->on = 1;
    v->channel = channel;
    v->note = note;
    v->gain = volume / 127.0f;
    v->freq = 440.0 * pow(2.0, (note - 69) / 12.0);
    v->attack = secs / 0.005f;
    v->release = secs / 0.08f;

    if (channel == PERCUSSION)
    {
	v->released = 1;
	v->env = 1;
	v->wave = W_NOISE;
	v->release = secs / 0.08f;			// hats, snares
	if (note == 35 || note == 36 || note == 41 || note == 43 || note == 45)
	{
	    v->wave = W_KICK;
	    v->freq = note < 40 ? 110 : 160;
	    v->release = secs / 0.18f;
	}
	else if (note == 49 || note == 51 || note == 57)
	    v->release = secs / 0.5f;			// cymbals
	return;
    }

    if (program < 8)       { v->wave = W_TRIANGLE; v->decay = secs / 1.5f; }
    else if (program < 16) { v->wave = W_TRIANGLE; v->decay = secs / 0.8f; }
    else if (program < 24) { v->wave = W_SQUARE; }			// organs
    else if (program < 32) { v->wave = W_PULSE; v->decay = secs / 2.5f; }// guitars
    else if (program < 40) { v->wave = W_TRIANGLE; v->decay = secs / 2.0f;
			     v->gain *= 1.8f; }				// bass
    else if (program < 56) { v->wave = W_SAW; v->attack = secs / 0.08f;
			     v->release = secs / 0.25f; }		// strings
    else if (program < 80) { v->wave = W_SQUARE; v->attack = secs / 0.03f; }
    else                   { v->wave = W_SAW; v->attack = secs / 0.05f; }
}

static void note_off(int channel, int note)
{
    int i;
    for (i = 0; i < VOICES; i++)
	if (voices[i].on && voices[i].channel == channel && voices[i].note == note)
	    voices[i].released = 1;
}

static int next_byte(void)
{
    if (songpos >= songlen)
    {
	songpos = songlen + 1;
	return -1;
    }
    return song[songpos++];
}

// run events until one that is followed by a delay
static void run_events(void)
{
    int ev, a, b, ch, c, guard = 0;

    while (guard++ < 4096)
    {
	ev = next_byte();
	if (ev < 0 || (ev & 0x70) == 0x60)		// end of score
	{
	    if (!looping) { playing = 0; return; }
	    rewind_song();
	    delay = 1;
	    return;
	}
	ch = ev & 15;
	switch (ev & 0x70)
	{
	  case 0x00:					// release
	    note_off(ch, next_byte() & 127);
	    break;
	  case 0x10:					// play
	    a = next_byte();
	    if (a & 0x80)
		mus[ch].lastvol = next_byte() & 127;
	    note_on(ch, a & 127, mus[ch].lastvol);
	    break;
	  case 0x20:					// pitch bend
	    a = next_byte() & 255;
	    mus[ch].bend = pow(2.0, (a - 128) / (64.0 * 12.0));
	    break;
	  case 0x30:					// system
	    a = next_byte() & 127;
	    if (a == 10 || a == 11)
		for (c = 0; c < VOICES; c++)
		    if (voices[c].channel == ch)
			voices[c].released = 1;
	    break;
	  case 0x40:					// controller
	    a = next_byte() & 127;
	    b = next_byte() & 127;
	    if (a == 0) mus[ch].program = b;
	    else if (a == 3) mus[ch].volume = b;
	    else if (a == 4) mus[ch].pan = b;
	    break;
	  case 0x50:					// end of measure
	    break;
	  default:
	    next_byte();
	    break;
	}
	if (ev & 0x80)
	{
	    int t = 0;
	    do {
		a = next_byte();
		if (a < 0) break;
		t = t * 128 + (a & 127);
	    } while (a & 128);
	    delay = t;
	    return;
	}
    }
}

static float voice_sample(voice_t *v)
{
    float	out, p;
    double	freq = v->freq;

    if (v->channel != PERCUSSION)
	freq *= mus[v->channel].bend;

    if (v->released)
    {
	v->env -= v->release;
    }
    else if (v->attack > 0)
    {
	v->env += v->attack;
	if (v->env >= 1) { v->env = 1; v->attack = 0; }
    }
    else
	v->env -= v->decay;

    if (v->env <= 0 && (v->released || v->attack <= 0))
    {
	v->on = 0;
	return 0;
    }

    v->phase += freq / PORT_RATE;
    v->phase -= floor(v->phase);
    p = (float)v->phase;

    switch (v->wave)
    {
      case W_SQUARE:	out = p < 0.5f ? 0.5f : -0.5f; break;
      case W_PULSE:	out = p < 0.3f ? 0.6f : -0.4f; break;
      case W_SAW:	out = p - 0.5f; break;
      case W_TRIANGLE:	out = 2 * fabsf(2 * p - 1) - 1; break;
      case W_KICK:
	out = (4 * fabsf(p - 0.5f) - 1) * 1.8f;
	v->freq *= 0.9993;
	break;
      default:
	noise ^= noise << 13; noise ^= noise >> 17; noise ^= noise << 5;
	out = ((int)(noise & 0xffff) - 0x8000) / 65536.0f;
	break;
    }
    return out * v->env * v->gain;
}

void port_audio(int16_t *out, int frames)
{
    int i, c;

    pthread_mutex_lock(&lock);
    for (i = 0; i < frames; i++)
    {
	float l = 0, r = 0;

	if (playing && !songpaused)
	{
	    if (ticksamples <= 0)
	    {
		if (delay <= 0)
		    run_events();
		delay--;
		ticksamples += PORT_RATE / 140.0;
	    }
	    ticksamples--;

	    for (c = 0; c < VOICES; c++)
	    {
		voice_t *v = &voices[c];
		float s, pan;
		if (!v->on)
		    continue;
		s = voice_sample(v) * mus[v->channel].volume / 127.0f;
		pan = mus[v->channel].pan / 127.0f;
		l += s * (1 - pan);
		r += s * pan;
	    }
	    l *= musicvolume / 15.0f * 6000;
	    r *= musicvolume / 15.0f * 6000;
	}

	for (c = 0; c < CHANNELS; c++)
	{
	    channel_t *ch = &channels[c];
	    int v;
	    if (!ch->s)
		continue;
	    v = ch->s->data[(int)ch->pos] - 128;
	    l += v * ch->left / 3;
	    r += v * ch->right / 3;
	    ch->pos += ch->step;
	    if (ch->pos >= ch->s->len)
		ch->s = NULL;
	}

	out[i * 2] = l > 32767 ? 32767 : l < -32768 ? -32768 : (int16_t)l;
	out[i * 2 + 1] = r > 32767 ? 32767 : r < -32768 ? -32768 : (int16_t)r;
    }
    pthread_mutex_unlock(&lock);
}

int I_RegisterSong(void *data)
{
    const unsigned char *d = data;
    int len, start;

    if (memcmp(d, "MUS\x1a", 4))	// only the original format
	return 0;
    len = d[4] | d[5] << 8;
    start = d[6] | d[7] << 8;

    pthread_mutex_lock(&lock);
    playing = 0;
    free(song);
    songlen = start + len;
    scorestart = start;
    song = malloc(songlen);
    memcpy(song, d, songlen);
    rewind_song();
    pthread_mutex_unlock(&lock);
    return 1;
}

void I_PlaySong(int handle, int loop)
{
    pthread_mutex_lock(&lock);
    if (handle && song)
    {
	all_notes_off();
	rewind_song();
	looping = loop;
	songpaused = 0;
	playing = 1;
    }
    pthread_mutex_unlock(&lock);
}

void I_StopSong(int handle)
{
    (void)handle;
    pthread_mutex_lock(&lock);
    playing = 0;
    all_notes_off();
    pthread_mutex_unlock(&lock);
}

void I_UnRegisterSong(int handle)
{
    I_StopSong(handle);
    pthread_mutex_lock(&lock);
    free(song);
    song = NULL;
    pthread_mutex_unlock(&lock);
}

void I_PauseSong(int handle) { (void)handle; songpaused = 1; }
void I_ResumeSong(int handle) { (void)handle; songpaused = 0; }
void I_SetMusicVolume(int volume) { musicvolume = volume < 0 ? 0 : volume > 15 ? 15 : volume; }

void I_InitSound(void) {}
void I_InitMusic(void) {}
void I_SetChannels(void) {}
void I_UpdateSound(void) {}
void I_SubmitSound(void) {}
void I_ShutdownSound(void) {}
void I_ShutdownMusic(void) {}
