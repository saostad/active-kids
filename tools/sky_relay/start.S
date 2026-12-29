/* A freestanding 68000 cartridge. Run in supervisor mode with interrupts masked.
   The display loop waits for VBlank directly. No BIOS, SDK or third-party data. */
    .section .vectors,"a"
    .long 0x00fffff0
    .long boot
    .rept 62
    .long fault
    .endr
    .space 256,0x20
    .text
    .global boot
boot:
    move.w #0x2700,%sr
    move.b 0xa10001,%d0
    and.b #15,%d0
    beq 1f
    move.l #0x53454741,0xa14000
1:
    move.w #0x100,0xa11100
    move.w #0,0xa11200
    lea 0xff0000,%a0
    moveq #0,%d0
    move.w #16383,%d1
2:
    move.l %d0,(%a0)+
    dbra %d1,2b
    jsr game
fault:
    bra fault
