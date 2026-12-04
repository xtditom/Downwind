#ifndef DOWNWIND_ALLOCATION_H
#define DOWNWIND_ALLOCATION_H

#include <stdint.h>
#include "quickjs.h"

typedef struct {
    uint64_t current;
    uint64_t peak;
    uint64_t limit;
    uint64_t limit_rejections;
    uint64_t allocator_failures;
    uint64_t first_failure_kind;  /* 1 = limit, 2 = underlying allocator */
    uint64_t first_failure_current;
    uint64_t first_failure_request;
    uint64_t first_failure_credit;
} DownwindAllocationStats;

JS_EXTERN void Downwind_GetAllocationStats(JSRuntime *rt, DownwindAllocationStats *result);

#endif
