import * as functions from "firebase-functions/v2/https";
import { db, COLLECTIONS, FieldValue } from "./admin";

const CONVERSATIONS = "conversations";
const MAX_MESSAGE_LENGTH = 4000;

function isActivePremiumStudent(user: FirebaseFirestore.DocumentData | undefined): boolean {
  const expiry = user?.premiumExpiresAt?.toDate?.() as Date | undefined;
  return user?.role === "STUDENT" &&
    user?.status === "ACTIVE" &&
    user?.isPremium === true &&
    expiry !== undefined &&
    expiry.getTime() > Date.now();
}

async function syncPremiumStatus(studentId: string): Promise<boolean> {
  const userRef = db.collection(COLLECTIONS.USERS).doc(studentId);
  const userSnap = await userRef.get();
  const user = userSnap.data();
  if (!userSnap.exists || user?.role !== "STUDENT" || user?.status !== "ACTIVE") return false;
  if (isActivePremiumStudent(user)) return true;

  const activeSubscription = await db.collection(COLLECTIONS.SUBSCRIPTIONS)
    .where("userId", "==", studentId)
    .where("status", "==", "ACTIVE")
    .where("endDate", ">", new Date())
    .get();
  const expiry = activeSubscription.docs.reduce<Date | null>((latest, doc) => {
    const candidate = doc.data().endDate?.toDate?.() as Date | undefined;
    return candidate && (!latest || candidate > latest) ? candidate : latest;
  }, null);
  await userRef.set({
    isPremium: expiry !== null,
    premiumExpiresAt: expiry,
  }, { merge: true });
  return expiry !== null;
}

function isTeacherVerified(
  user: FirebaseFirestore.DocumentData | undefined,
  teacher: FirebaseFirestore.DocumentData | undefined
): boolean {
  const isApproved = teacher
    ? teacher.verificationStatus === "VERIFIED" || teacher.verificationStatus === "APPROVED"
    : user?.isVerifiedTeacher === true &&
      (user?.teacherVerificationStatus === "VERIFIED" || user?.teacherVerificationStatus === "APPROVED");
  return user?.role === "TEACHER" && user?.status === "ACTIVE" && isApproved;
}

async function requireSignedIn(uid: string | undefined): Promise<string> {
  if (!uid) throw new functions.HttpsError("unauthenticated", "Sign in to use teacher chat.");
  return uid;
}

export const listVerifiedTeachers = functions.onCall(async (request) => {
  const uid = await requireSignedIn(request.auth?.uid);
  const userSnap = await db.collection(COLLECTIONS.USERS).doc(uid).get();
  const user = userSnap.data();
  if (!userSnap.exists || !["STUDENT", "TEACHER"].includes(user?.role)) {
    throw new functions.HttpsError("permission-denied", "A student or teacher account is required.");
  }

  const [verifiedSnap, approvedSnap] = await Promise.all([
    db.collection(COLLECTIONS.TEACHERS).where("verificationStatus", "==", "VERIFIED").limit(100).get(),
    db.collection(COLLECTIONS.TEACHERS).where("verificationStatus", "==", "APPROVED").limit(100).get(),
  ]);
  const seen = new Set<string>();
  const entries = [];
  for (const teacherDoc of [...verifiedSnap.docs, ...approvedSnap.docs]) {
    const teacherId = String(teacherDoc.data().userId ?? teacherDoc.id);
    if (seen.has(teacherId)) continue;
    seen.add(teacherId);
    const profileSnap = await db.collection(COLLECTIONS.USERS).doc(teacherId).get();
    const profile = profileSnap.data();
    const teacher = teacherDoc.data();
    if (!profileSnap.exists || profile?.role !== "TEACHER" || profile?.status !== "ACTIVE") continue;
    entries.push({
      teacherId,
      fullName: String(profile.fullName ?? teacher.fullName ?? "Teacher"),
      region: String(profile.region ?? ""),
      subjectsTaught: Array.isArray(teacher.subjectsTaught) ? teacher.subjectsTaught : [],
      bio: String(teacher.bio ?? ""),
      isVerifiedTeacher: true,
    });
  }
  return { teachers: entries };
});

export const startTeacherConversation = functions.onCall(async (request) => {
  const studentId = await requireSignedIn(request.auth?.uid);
  const teacherId = request.data?.teacherId;
  if (typeof teacherId !== "string" || teacherId.trim().length === 0 || teacherId === studentId) {
    throw new functions.HttpsError("invalid-argument", "A valid teacherId is required.");
  }

  const studentRef = db.collection(COLLECTIONS.USERS).doc(studentId);
  const teacherRef = db.collection(COLLECTIONS.USERS).doc(teacherId);
  const teacherProfileRef = db.collection(COLLECTIONS.TEACHERS).doc(teacherId);
  const conversationRef = db.collection(CONVERSATIONS).doc(`${studentId}_${teacherId}`);

  if (!(await syncPremiumStatus(studentId))) {
    throw new functions.HttpsError("permission-denied", "An active Premium student plan is required to start a conversation.");
  }

  await db.runTransaction(async (transaction) => {
    const [studentSnap, teacherSnap, teacherProfileSnap, conversationSnap] = await Promise.all([
      transaction.get(studentRef),
      transaction.get(teacherRef),
      transaction.get(teacherProfileRef),
      transaction.get(conversationRef),
    ]);
    const student = studentSnap.data();
    const teacher = teacherSnap.data();
    const teacherProfile = teacherProfileSnap.data();
    if (!studentSnap.exists || !isActivePremiumStudent(student)) {
      throw new functions.HttpsError("permission-denied", "An active Premium student plan is required to start a conversation.");
    }
    if (!teacherSnap.exists || !isTeacherVerified(teacher, teacherProfile)) {
      throw new functions.HttpsError("failed-precondition", "This teacher is not currently verified.");
    }
    if (conversationSnap.exists) return;

    transaction.create(conversationRef, {
      participants: [studentId, teacherId],
      studentId,
      teacherId,
      studentName: String(student?.fullName ?? ""),
      teacherName: String(teacher?.fullName ?? teacherProfile?.fullName ?? "Teacher"),
      studentPremiumAtStart: true,
      studentPremiumExpiresAt: student?.premiumExpiresAt ?? null,
      teacherVerifiedAtStart: true,
      teacherVerificationStatus: "VERIFIED",
      lastMessage: "",
      lastMessageAt: FieldValue.serverTimestamp(),
      unreadCount: { [studentId]: 0, [teacherId]: 0 },
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
  });

  return { conversationId: conversationRef.id };
});

export const sendChatMessage = functions.onCall(async (request) => {
  const uid = await requireSignedIn(request.auth?.uid);
  const conversationId = request.data?.conversationId;
  const text = typeof request.data?.text === "string" ? request.data.text.trim() : "";
  if (typeof conversationId !== "string" || conversationId.length === 0) {
    throw new functions.HttpsError("invalid-argument", "A conversationId is required.");
  }
  if (!text || text.length > MAX_MESSAGE_LENGTH) {
    throw new functions.HttpsError("invalid-argument", `Messages must be 1-${MAX_MESSAGE_LENGTH} characters.`);
  }

  const conversationRef = db.collection(CONVERSATIONS).doc(conversationId);
  const senderRef = db.collection(COLLECTIONS.USERS).doc(uid);
  const messageRef = conversationRef.collection("messages").doc();

  const preliminaryConversation = await conversationRef.get();
  if (preliminaryConversation.exists && preliminaryConversation.data()?.studentId === uid) {
    await syncPremiumStatus(uid);
  }

  await db.runTransaction(async (transaction) => {
    const conversationSnap = await transaction.get(conversationRef);
    if (!conversationSnap.exists) {
      throw new functions.HttpsError("not-found", "Conversation not found.");
    }
    const conversation = conversationSnap.data()!;
    if (!Array.isArray(conversation.participants) || !conversation.participants.includes(uid)) {
      throw new functions.HttpsError("permission-denied", "You are not a participant in this conversation.");
    }

    const studentId = String(conversation.studentId ?? "");
    const teacherId = String(conversation.teacherId ?? "");
    const recipientId = uid === studentId ? teacherId : studentId;
    const [senderSnap, teacherSnap, teacherProfileSnap] = await Promise.all([
      transaction.get(senderRef),
      transaction.get(db.collection(COLLECTIONS.USERS).doc(teacherId)),
      transaction.get(db.collection(COLLECTIONS.TEACHERS).doc(teacherId)),
    ]);
    const sender = senderSnap.data();
    if (!senderSnap.exists) {
      throw new functions.HttpsError("permission-denied", "Sender profile not found.");
    }
    if (!isTeacherVerified(teacherSnap.data(), teacherProfileSnap.data())) {
      throw new functions.HttpsError("failed-precondition", "Teacher verification is required to use chat.");
    }
    if (uid === studentId && !isActivePremiumStudent(sender)) {
      throw new functions.HttpsError("permission-denied", "An active Premium plan is required to send messages.");
    }
    if (uid !== studentId && uid !== teacherId) {
      throw new functions.HttpsError("permission-denied", "You are not a participant in this conversation.");
    }
    if (uid === teacherId && !isTeacherVerified(sender, teacherProfileSnap.data())) {
      throw new functions.HttpsError("permission-denied", "Only verified teachers can reply.");
    }

    const unreadCount = conversation.unreadCount ?? {};
    transaction.create(messageRef, {
      senderId: uid,
      senderRole: uid === studentId ? "STUDENT" : "TEACHER",
      text,
      createdAt: FieldValue.serverTimestamp(),
    });
    transaction.update(conversationRef, {
      lastMessage: text,
      lastMessageAt: FieldValue.serverTimestamp(),
      unreadCount: { ...unreadCount, [uid]: 0, [recipientId]: Number(unreadCount[recipientId] ?? 0) + 1 },
      updatedAt: FieldValue.serverTimestamp(),
    });
  });

  return { messageId: messageRef.id };
});

export const markConversationRead = functions.onCall(async (request) => {
  const uid = await requireSignedIn(request.auth?.uid);
  const conversationId = request.data?.conversationId;
  if (typeof conversationId !== "string" || conversationId.length === 0) {
    throw new functions.HttpsError("invalid-argument", "A conversationId is required.");
  }
  const ref = db.collection(CONVERSATIONS).doc(conversationId);
  await db.runTransaction(async (transaction) => {
    const snap = await transaction.get(ref);
    if (!snap.exists) throw new functions.HttpsError("not-found", "Conversation not found.");
    const conversation = snap.data()!;
    if (!Array.isArray(conversation.participants) || !conversation.participants.includes(uid)) {
      throw new functions.HttpsError("permission-denied", "You are not a participant in this conversation.");
    }
    if (uid === conversation.teacherId) {
      const [teacherSnap, teacherProfileSnap] = await Promise.all([
        transaction.get(db.collection(COLLECTIONS.USERS).doc(uid)),
        transaction.get(db.collection(COLLECTIONS.TEACHERS).doc(uid)),
      ]);
      if (!isTeacherVerified(teacherSnap.data(), teacherProfileSnap.data())) {
        throw new functions.HttpsError("permission-denied", "Only verified teachers can access chat.");
      }
    }
    const unreadCount = conversation.unreadCount ?? {};
    transaction.update(ref, { unreadCount: { ...unreadCount, [uid]: 0 } });
  });
  return { ok: true };
});
