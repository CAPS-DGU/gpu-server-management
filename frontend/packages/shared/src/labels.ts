// Display labels for API enums and error codes. All text goes through t() so a locale can replace it.
import { ApiError, NetworkError } from "./api/client";
import type {
  EndReason,
  EventType,
  InstanceStatus,
  NodeStatus,
  Role,
  UserStatus,
} from "./api/types";
import { translate as t } from "./i18n";

export type Tone = "ok" | "warn" | "danger" | "info" | "neutral" | "accent";

export function instanceStatus(s: InstanceStatus | undefined): {
  label: string;
  tone: Tone;
  busy?: boolean;
} {
  switch (s) {
    case "REQUESTED":
      return { label: t("Pending"), tone: "info", busy: true };
    case "PROVISIONING":
      return { label: t("Starting"), tone: "info", busy: true };
    case "RUNNING":
      return { label: t("Running"), tone: "ok" };
    case "STOPPING":
      return { label: t("Stopping"), tone: "warn", busy: true };
    case "STOPPED":
      return { label: t("Stopped"), tone: "neutral" };
    case "REJECTED":
      return { label: t("Not started"), tone: "danger" };
    case "FAILED":
      return { label: t("Failed"), tone: "danger" };
    case "LOST":
      return { label: t("Lost contact"), tone: "danger" };
    default:
      return { label: "—", tone: "neutral" };
  }
}

export const ACTIVE_STATUSES: InstanceStatus[] = [
  "REQUESTED",
  "PROVISIONING",
  "RUNNING",
  "STOPPING",
];
export const isActive = (s: InstanceStatus | undefined) =>
  !!s && ACTIVE_STATUSES.includes(s);

export function endReason(r: EndReason | undefined | null): string {
  switch (r) {
    case "USER_STOP":
      return t("Stopped by you");
    case "ADMIN_STOP":
      return t("Stopped by an administrator");
    case "HOST_OOM":
      return t("Ran out of system memory (RAM)");
    case "KILLED":
      return t("The instance ended by itself");
    case "VRAM_OVERUSE":
      return t("GPU memory went over the limit");
    case "DISK_OVERUSE":
      return t("System disk went over the limit");
    case "NO_CAPACITY":
      return t("The option was all in use");
    case "INIT_FAILED":
      return t("The instance could not start");
    case "RUNNER_TIMEOUT":
      return t("No GPU server took the request in time");
    case "NODE_LOST":
      return t("The GPU server restarted or went offline");
    case "TIME_LIMIT":
      return t("Reached the run-time limit");
    case "AUTO_STOP":
      return t("Stopped by the automatic stop setting");
    case "CREDIT_EXHAUSTED":
      return t("Credits ran out");
    case "LAB_CREDIT_EXHAUSTED":
      return t("The lab's credits ran out");
    case "LAB_LIMIT_REACHED":
      return t("Reached the weekly limit of the lab's credits");
    case "LAB_REMOVED":
      return t("No longer a member of the lab that paid");
    default:
      return "";
  }
}

/** End reason as an administrator reads it (subject is the user, not "you"). */
export function endReasonAdmin(r: EndReason | undefined | null): string {
  if (r === "USER_STOP") return t("Stopped by the user");
  return endReason(r);
}

export function nodeStatus(
  s: NodeStatus | undefined,
  online?: boolean,
  update?: "UPDATING" | "FAILED" | null,
): { label: string; tone: Tone } {
  // An updating server restarts its runner or reboots, so "Offline" would be the wrong thing to read then.
  if (update === "UPDATING") return { label: t("Updating"), tone: "info" };
  if (update === "FAILED") return { label: t("Update failed"), tone: "danger" };
  if ((s === "ACTIVE" || s === "DRAINING" || s === "READY") && online === false)
    return { label: t("Offline"), tone: "danger" };
  switch (s) {
    case "DISCOVERED":
      return { label: t("Waiting for registration"), tone: "accent" };
    case "PENDING":
      return { label: t("Calibrating"), tone: "info" };
    case "READY":
      return { label: t("Ready"), tone: "warn" };
    case "ACTIVE":
      return { label: t("In service"), tone: "ok" };
    case "DRAINING":
      return { label: t("Draining"), tone: "warn" };
    case "CALIBRATION_FAILED":
      return { label: t("Calibration failed"), tone: "danger" };
    default:
      return { label: "—", tone: "neutral" };
  }
}

export function role(r: Role | undefined): string {
  switch (r) {
    case "STUDENT":
      return t("Student");
    case "RESEARCHER":
      return t("Researcher");
    case "ADMIN":
      return t("Administrator");
    default:
      return "—";
  }
}

export function userStatus(s: UserStatus | undefined): {
  label: string;
  tone: Tone;
} {
  switch (s) {
    case "PENDING":
      return { label: t("Awaiting approval"), tone: "accent" };
    case "ACTIVE":
      return { label: t("Active"), tone: "ok" };
    case "DISABLED":
      return { label: t("Disabled"), tone: "neutral" };
    case "DORMANT":
      return { label: t("Dormant"), tone: "neutral" };
    default:
      return { label: "—", tone: "neutral" };
  }
}

export function eventType(e: EventType | undefined): string {
  switch (e) {
    case "INSTANCE_REJECTED":
      return t("Instance not started");
    case "INSTANCE_START_FAILED":
      return t("Instance failed to start");
    case "INSTANCE_TERMINATED":
      return t("Instance ended unexpectedly");
    case "INSTANCE_FORCE_STOPPED":
      return t("Instance stopped by an administrator");
    case "INSTANCE_LOST":
      return t("Instance lost");
    case "NODE_OFFLINE":
      return t("Server offline");
    case "NODE_ONLINE":
      return t("Server back online");
    case "NODE_CALIBRATED":
      return t("Server calibrated");
    case "NODE_UPDATE_STARTED":
      return t("Server update started");
    case "NODE_UPDATED":
      return t("Server updated");
    case "NODE_UPDATE_FAILED":
      return t("Server update failed");
    case "RUNNER_RELEASE_APPROVED":
      return t("Runner release approved");
    case "NODE_CALIBRATION_FAILED":
      return t("Calibration failed");
    case "NODE_CONNECTED":
      return t("New server connected");
    case "CREDIT_LOW":
      return t("Credits running low");
    case "USER_SIGNUP_REQUESTED":
      return t("Sign-up request");
    case "SIGNIN_PAUSED":
      return t("Sign-in paused (wrong passwords)");
    case "ACCESS_ENDING":
      return t("Access period ending");
    case "SSH_KEY_EXPIRING":
      return t("SSH key expiring");
    case "SSH_KEY_EXPIRED":
      return t("SSH key expired");
    case "RUN_TIME_WARNING":
      return t("Automatic stop soon");
    case "RUN_TIME_STOPPED":
      return t("Stopped automatically");
    case "CREDIT_STOPPED":
      return t("Stopped when credits ran out");
    case "LAB_CREDIT_LOW":
      return t("Lab credits running low");
    case "LAB_LIMIT_LOW":
      return t("Weekly limit of lab credits almost reached");
    case "LAB_CREDIT_STOPPED":
      return t("Stopped: the lab no longer pays");
    case "LAB_INVITED":
      return t("Invitation to a lab");
    case "LAB_MEMBER_REMOVED":
      return t("Removed from a lab");
    case "USER_DELETED":
      return t("Account deleted");
    default:
      return "—";
  }
}

const ERRORS: Record<string, string> = {
  VALIDATION_FAILED: "Some fields need attention.",
  PASSWORD_MISMATCH: "Your current password is not correct.",
  SSH_KEY_INVALID:
    "This is not a public key. Paste the whole contents of your .pub file.",
  INVALID_AMOUNT: "Check the amount.",
  INVALID_CREDENTIALS: "Incorrect student ID or password.",
  TOKEN_EXPIRED: "Your session has expired. Sign in again.",
  TOKEN_INVALID: "Your session has ended. Sign in again.",
  ACCOUNT_PENDING: "This account is waiting for approval.",
  ACCOUNT_DISABLED: "This account has been disabled. Contact an administrator.",
  ACCOUNT_DORMANT:
    "This account is dormant. Ask an administrator to reactivate it.",
  INITIAL_PASSWORD_EXPIRED:
    "The initial password has expired. Ask an administrator for a new one.",
  PASSWORD_CHANGE_REQUIRED: "Change your password to continue.",
  FORBIDDEN: "You do not have permission to do that.",
  TIER_NOT_ALLOWED: "You cannot use this option.",
  NOT_FOUND: "Not found. It may have been removed.",
  STUDENT_NO_DUPLICATED: "An account with this student ID already exists.",
  USER_NOT_PENDING: "This account is not waiting for approval.",
  USER_IN_USE:
    "This account has an active instance and cannot be deleted. Stop its instances first.",
  SSH_KEY_DUPLICATED: "You have already added this key.",
  SSH_KEY_EXPIRED: "This key has expired. Create a new key and add that one.",
  SSH_KEY_LIMIT_EXCEEDED: "You can add up to 10 SSH keys.",
  LAB_NAME_DUPLICATED: "A lab with this name already exists.",
  NODE_NAME_DUPLICATED: "A server with this name already exists.",
  INVALID_NODE_STATE: "The server is not in a state that allows this.",
  NODE_NOT_READY: "The server cannot go into service yet.",
  NODE_NOT_EMPTY: "Stop the instances on this server first.",
  NODE_IN_USE: "This server has instance history and cannot be deleted.",
  TIER_NAME_DUPLICATED: "A size with this name already exists.",
  GPU_PLAN_TOO_LARGE: "These seats do not fit on the GPU.",
  GPU_TIER_IN_USE: "You cannot remove seats that are in use.",
  NO_CAPACITY:
    "This option is all in use right now. Choose another one, or try again later.",
  SERVER_MAINTENANCE:
    "The servers for this option are under maintenance. Try again in a few minutes, or choose another option.",
  INSTANCE_LIMIT_EXCEEDED:
    "You are running as many instances as you are allowed at once. Stop one first.",
  INSTANCE_NAME_DUPLICATED:
    "You already have an active instance with this name.",
  INSUFFICIENT_CREDIT:
    "You have no credits left. To start an instance, ask an administrator for credits.",
  LAB_CREDIT_UNAVAILABLE:
    "The lab's credits cannot pay for this instance now. Choose your own credits, or ask the head of your lab.",
  LAB_INVITEE_NOT_FOUND:
    "No account that can be invited has this student ID. Check the number.",
  LAB_ALREADY_MEMBER: "This person is already a member of the lab.",
  LAB_INVITATION_DUPLICATED: "This person already has an invitation from the lab.",
  LAB_INVITATION_CLOSED: "This invitation has expired or was canceled.",
  LAB_HEAD_CANNOT_MOVE:
    "A lab head cannot move to another lab. Hand the head role over to another member first.",
  INVALID_INSTANCE_STATE: "The instance is not in a state that allows this.",
  HOME_IN_USE: "An instance is using this home. Stop it first.",
  HOME_BEING_DELETED:
    "An earlier home with this name is still being deleted. Try again in a few minutes.",
  CAPTCHA_REQUIRED: "Wait a moment and try again.",
  CAPTCHA_INVALID: "The check expired. Try again.",
  TWO_FACTOR_CODE_INVALID:
    "The code is not correct. Enter the current 6-digit code from your authenticator app.",
  TWO_FACTOR_CHALLENGE_EXPIRED:
    "Sign-in took too long or had too many wrong codes. Start again with your password.",
  TWO_FACTOR_SETUP_REQUIRED:
    "Administrators must set up two-step sign-in first.",
  TWO_FACTOR_REQUIRED:
    "Two-step sign-in is required for administrators and cannot be turned off.",
  TWO_FACTOR_STATE: "Two-step sign-in changed meanwhile. Reload the page.",
  NOTEBOOK_UNAVAILABLE: "JupyterLab is not available for this instance.",
  TOO_MANY_REQUESTS: "Too many attempts. Wait a moment and try again.",
  RELEASE_LIST_UNAVAILABLE:
    "The release list could not be read from GitHub. Try again in a moment.",
  INTERNAL_ERROR: "Something went wrong on our side. Try again.",
};

/** A user-facing message for an error from the API (or the network). */
export function errorMessage(e: unknown): string {
  if (e instanceof NetworkError)
    return t("Cannot reach the server. Check your connection and try again.");
  if (e instanceof ApiError) {
    const text = ERRORS[e.code];
    if (text) return t(text);
    if (e.status >= 500) return t(ERRORS.INTERNAL_ERROR);
    return t("The request failed ({status}).", { status: e.status });
  }
  return t(ERRORS.INTERNAL_ERROR);
}

export function errorCode(e: unknown): string | undefined {
  return e instanceof ApiError ? e.code : undefined;
}

/**
 * The descriptions of the seeded instance tiers are data (an administrator can rewrite them), shown through
 * t(description). Naming them here keeps their translations in the locale tables.
 */
export function seededTierNotes(): string[] {
  return [
    t("Older small cards (GTX 16, RTX 20). Practice and small models."),
    t("RTX 30 series. Classes, practice and small training runs."),
    t("RTX 40 series. Everyday training and inference."),
    t("RTX 50 series. The newest consumer cards."),
    t("Workstation cards with large memory. Research."),
    t("Data-centre cards for large models."),
  ];
}
