import 'leaflet/dist/leaflet.css'
import type { LatLngTuple } from 'leaflet'
import { CircleMarker, MapContainer, TileLayer, useMapEvents } from 'react-leaflet'

interface Props {
  position: LatLngTuple | null
  onPick: (latitude: number, longitude: number) => void
}

const SRI_LANKA: LatLngTuple = [7.87, 80.77]

/** A click on the map chooses the place of the delivery. */
export function PositionMap({ position, onPick }: Props) {
  return (
    <MapContainer center={SRI_LANKA} zoom={7} className="isolate h-72 rounded-md border border-line">
      <TileLayer
        url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
      />
      <ClickReader onPick={onPick} />
      {position && <CircleMarker center={position} radius={9} pathOptions={{ color: '#a32a1e', fillOpacity: 0.6 }} />}
    </MapContainer>
  )
}

function ClickReader({ onPick }: Pick<Props, 'onPick'>) {
  useMapEvents({
    click: (event) => {
      // The map repeats to the left and right. wrap() gives the real longitude, between -180 and 180.
      const { lat, lng } = event.latlng.wrap()
      onPick(lat, lng)
    },
  })
  return null
}
