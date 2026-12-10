#include <stdbool.h>

/**
 * Set by genesis_jni.c when loading Nintendo DS "Sonic Classic Collection" ROM dumps.
 * Those dumps replaced 68K Bcc.S (0x6xxx) branch opcodes in tight loops with Line-A (0xAxxx)
 * and Line-F (0xFxxx) speedhack hints for the DS jEnesisDS emulator. When enabled, Line-A/F
 * opcodes transparently execute as their original 0x6xxx conditional branches instead of
 * halting on the dummy error vector.
 */
bool g_classic_collection_bcc_mode = false;

extern int vdp_68k_irq_ack(int int_level);
static const unsigned char m68ki_cycles[0x10000];
static void m68k_classic_collection_bcc(void);

#define m68ki_cpu m68k
#define MUL (7)

#include "m68kconf.h"
#include "m68kcpu.h"

#define m68ki_exception_1010() do { \
    if (g_classic_collection_bcc_mode) { \
        m68k_classic_collection_bcc(); \
        return; \
    } \
    m68ki_exception_1010(); \
} while (0)

#define m68ki_exception_1111() do { \
    if (g_classic_collection_bcc_mode) { \
        m68k_classic_collection_bcc(); \
        return; \
    } \
    m68ki_exception_1111(); \
} while (0)

#include "m68kcpu.c"

static void m68k_classic_collection_bcc(void) {
    REG_IR = (REG_IR & 0x0FFF) | 0x6000;
    m68ki_instruction_jump_table[REG_IR]();
}
