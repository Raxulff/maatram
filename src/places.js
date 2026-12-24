/* Areas a student or a venue can be picked from, with their position on the map. */
export const PLACES = [
  ["Adyar, Chennai", 13.0067, 80.2570], ["Ambattur, Chennai", 13.1143, 80.1548], ["Anna Nagar, Chennai", 13.0850, 80.2101], ["Avadi, Chennai", 13.1067, 80.0970],
  ["Chromepet, Chennai", 12.9516, 80.1462], ["Guindy, Chennai", 13.0067, 80.2206], ["Kelambakkam, Chennai", 12.7867, 80.2195], ["Kolathur, Chennai", 13.1240, 80.2120],
  ["Kundrathur, Chennai", 12.9970, 80.0970], ["Madhavaram, Chennai", 13.1488, 80.2306], ["Medavakkam, Chennai", 12.9200, 80.1920], ["Mylapore, Chennai", 13.0368, 80.2676],
  ["Pallavaram, Chennai", 12.9675, 80.1491], ["Perambur, Chennai", 13.1210, 80.2330], ["Poonamallee, Chennai", 13.0473, 80.0945], ["Porur, Chennai", 13.0382, 80.1565],
  ["Red Hills, Chennai", 13.1950, 80.1840], ["Sholinganallur, Chennai", 12.9010, 80.2279], ["T. Nagar, Chennai", 13.0418, 80.2341], ["Tambaram, Chennai", 12.9249, 80.1000],
  ["Thiruvanmiyur, Chennai", 12.9830, 80.2594], ["Tiruvottiyur, Chennai", 13.1600, 80.3000], ["Vadapalani, Chennai", 13.0500, 80.2121], ["Velachery, Chennai", 12.9815, 80.2180],
  ["Villivakkam, Chennai", 13.1080, 80.2050], ["Washermanpet, Chennai", 13.1149, 80.2870], ["Chengalpattu", 12.6921, 79.9765], ["Guduvanchery", 12.8456, 80.0606],
  ["Gummidipoondi", 13.4070, 80.1090], ["Kanchipuram", 12.8342, 79.7036], ["Padappai", 12.8800, 80.0200], ["Ponneri", 13.3380, 80.1950],
  ["Sriperumbudur", 12.9675, 79.9419], ["Thiruvallur", 13.1231, 79.9120], ["Arakkonam", 13.0840, 79.6710], ["Ranipet", 12.9320, 79.3330],
  ["Vellore", 12.9165, 79.1325], ["Tiruvannamalai", 12.2253, 79.0747], ["Villupuram", 11.9401, 79.4861], ["Puducherry", 11.9416, 79.8083],
  ["Cuddalore", 11.7480, 79.7714], ["Krishnagiri", 12.5266, 78.2141], ["Hosur", 12.7409, 77.8253], ["Dharmapuri", 12.1211, 78.1582],
  ["Salem", 11.6643, 78.1460], ["Namakkal", 11.2189, 78.1677], ["Rasipuram", 11.4600, 78.1800], ["Tiruchengode", 11.3820, 77.8950],
  ["Erode", 11.3410, 77.7172], ["Perundurai", 11.2750, 77.5870], ["Gobichettipalayam", 11.4550, 77.4420], ["Tiruppur", 11.1085, 77.3411],
  ["Coimbatore (Gandhipuram)", 11.0168, 76.9558], ["Saravanampatti, Coimbatore", 11.0790, 76.9990], ["Kovaipudur, Coimbatore", 10.9380, 76.9320], ["Ukkadam, Coimbatore", 10.9900, 76.9600],
  ["Pollachi", 10.6589, 77.0085], ["Mettupalayam", 11.2990, 76.9350], ["Ooty", 11.4102, 76.6950], ["Karur", 10.9601, 78.0766],
  ["Trichy (Tiruchirappalli)", 10.7905, 78.7047], ["Samayapuram, Trichy", 10.9230, 78.7380], ["Musiri", 10.9530, 78.4440], ["Perambalur", 11.2320, 78.8800],
  ["Thanjavur", 10.7870, 79.1378], ["Kumbakonam", 10.9617, 79.3881], ["Nagapattinam", 10.7672, 79.8449], ["Pudukkottai", 10.3833, 78.8001],
  ["Dindigul", 10.3673, 77.9803], ["Madurai", 9.9252, 78.1198], ["Sivakasi", 9.4533, 77.8024], ["Tirunelveli", 8.7139, 77.7567],
  ["Thoothukudi", 8.7642, 78.1348], ["Nagercoil", 8.1833, 77.4119],
];
/** The position inside a long Google Maps link, or null. */
export function coordsFromLink(link) {
  if (!link) return null;
  let s = link; try { s = decodeURIComponent(link); } catch {}
  const m = s.match(/(?:@|[?&](?:q|ll|query|destination)=)(-?\d{1,2}\.\d+),\s*(-?\d{1,3}\.\d+)/);
  return m ? [Number(m[1]), Number(m[2])] : null;
}
export const kmText = km => km == null ? "" : km < 10 ? `${km.toFixed(1)} km` : `${Math.round(km)} km`;
