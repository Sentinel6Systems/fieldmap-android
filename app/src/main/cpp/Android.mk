# Push-to-talk's Codec 2: the speech codec only (no FreeDV, no modems), from the sources and tables
# that app/build.gradle.kts fetches and makes under CODEC2_DIR, and the JNI wrapper here.
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := fmcodec2
C2 := $(CODEC2_DIR)/src
LOCAL_SRC_FILES := \
    $(LOCAL_PATH)/codec2_jni.c \
    $(addprefix $(C2)/, codec2.c lpc.c nlp.c postfilter.c sine.c codec2_fft.c kiss_fft.c kiss_fftr.c \
        interp.c lsp.c mbest.c newamp1.c phase.c quantise.c pack.c dump.c) \
    $(wildcard $(CODEC2_DIR)/gen/*.c)
LOCAL_C_INCLUDES := $(C2) $(CODEC2_DIR)/gen
LOCAL_CFLAGS := -O2 -Wno-unused-parameter -Wno-unused-variable -Wno-unused-but-set-variable
LOCAL_LDLIBS := -lm
include $(BUILD_SHARED_LIBRARY)
