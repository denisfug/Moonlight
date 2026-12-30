/* Excerpt of the GoldHEN Plugins SDK (MIT, see LICENSE), commit bcea3c7: only what frees /data and
 * the USB drives. Kept here because the package built on GitHub silently came out without it. */
#include <stddef.h>
#include <stdint.h>

#include "GoldHEN.h"

int orbis_syscall(int num, ...);

__asm__(
    ".att_syntax prefix\n"
    ".globl orbis_syscall\n"
    "orbis_syscall:\n"
    "  movq $0, %rax\n"
    "  movq %rcx, %r10\n"
    "  syscall\n"
    "  jb gh_err\n"
    "  retq\n"
    "gh_err:\n"
    "  pushq %rax\n"
    "  callq __error\n"
    "  popq %rcx\n"
    "  movl %ecx, 0(%rax)\n"
    "  movq $0xFFFFFFFFFFFFFFFF, %rax\n"
    "  movq $0xFFFFFFFFFFFFFFFF, %rdx\n"
    "  retq\n"
);

int sys_sdk_cmd(uint64_t cmd, void *data) { return orbis_syscall(500, cmd, data); }
int sys_sdk_jailbreak(struct jailbreak_backup *jb) { return sys_sdk_cmd(GOLDHEN_SDK_CMD_JAILBREAK, jb); }
