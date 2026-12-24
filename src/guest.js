/* Somebody who joined a practice run with their own phone (see PracticeService on the server). */
export const isGuest = email => /@guest\.maatram\.invalid$/i.test(email || "");
